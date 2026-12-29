"""
1-to-1 Python mirror of:
  - DeviceContextClassifier (app/src/main/java/com/example/neural/DeviceContextClassifier.kt)
  - FeatureEncoder & UrgeNeuralNetwork (app/src/main/java/com/example/neural/UrgeNeuralEngine.kt)
  - PatternHourlyEngine (app/src/main/java/com/example/neural/PatternHourlyEngine.kt)

Used both for offline mock-dataset ground-truth generation and for verifying
exact parity between the Kotlin engines and Python/Colab GPU training.
"""

from __future__ import annotations

import math
import random
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from typing import Dict, List, Optional, Set, Tuple


# ---------------------------------------------------------------------------
# Enums & Constants (Verbatim from NeuralEntities.kt & PatternHourlyEngine.kt)
# ---------------------------------------------------------------------------

CONTEXT_STATES = [
    "LATE_NIGHT_CHARGING",
    "RAPID_APP_HOPPING",
    "POST_SESSION_REBOUND",
    "WORK_FOCUS",
    "EVENING_WINDDOWN",
    "MORNING_WAKEUP",
    "MIDDAY_BREAK",
]

TRIGGERS = [
    "BOREDOM",
    "STRESS",
    "PROCRASTINATION",
    "FATIGUE",
    "HABIT_LOOP",
    "LONELINESS",
    "AUTO_SIGNAL",
]

POSITIVE_OUTCOMES = {"SCROLLED", "BLOCKED"}

# PatternHourlyEngine locked specification constants
NORMAL_EMA_ALPHA = 0.20
SURGE_CLAMP_EMA_ALPHA = 0.10
CLEAN_ACTIVE_HOUR_DECAY = 0.90
ROLLING_WINDOW_DAYS = 14
PROMOTION_RAMP_FACTOR = 0.70
DEMOTION_THRESHOLD = 0.25

PROMOTION_REQUIRED_DAYS = 3
ESCALATION_REQUIRED_DAYS = 3
CONTEXT_SHIFT_REQUIRED_DAYS = 2
CONTEXT_MATCH_THRESHOLD = 0.50
CALIBRATING_ACTIVE_DAYS_REQUIRED = 2
DEDUP_WINDOW_MS = 5 * 60_000
LIVE_CAP_PCT = 95
MIN_COMPULSIVE_SESSION_SECONDS = 15
MAX_CONSOLIDATED_SLOT_HISTORY = 400
MAX_ACTIVE_DAYS_TRACKED = 60

DEFAULT_MONITORED_PACKAGES = {
    "com.instagram.android",
    "com.google.android.youtube",
    "com.zhiliaoapp.musically",
    "com.ss.android.ugc.trill",
    "com.facebook.katana",
    "com.snapchat.android",
    "com.twitter.android",
    "com.reddit.frontpage",
}

SHORT_FORM_PACKAGE_KEYWORDS = [
    "instagram", "youtube", "musically", "trill", "tiktok",
    "snapchat", "facebook", "twitter", "reddit",
]

UTILITY_PACKAGE_PREFIXES = [
    "com.android.settings",
    "com.android.systemui",
    "com.android.launcher",
    "com.google.android.apps.nexuslauncher",
    "com.google.android.dialer",
    "com.google.android.contacts",
    "com.google.android.deskclock",
    "com.google.android.calculator",
    "com.google.android.calendar",
    "com.google.android.gm",
    "com.google.android.apps.messaging",
    "com.google.android.apps.maps",
    "com.google.android.apps.docs",
    "com.sec.android.app.launcher",
    "com.example",
    "com.aistudio.access",
]

UTILITY_EXACT_PACKAGES = {
    "android",
    "com.whatsapp",
    "org.telegram.messenger",
    "com.slack",
    "com.spotify.music",
}

FEATURE_NAMES = [
    "Time of Day", "Circadian Rhythm", "Weekday Cycle", "Weekly Rhythm",
    "Weekend", "Late Night", "Rebound Gap", "60m Burst Density",
    "Session Length", "7-Day Urge Rate",
    "Late-Night Charging", "Rapid App-Hopping", "Post-Session Rebound",
    "Work / Focus", "Evening Wind-Down", "Morning Wake-Up",
    "Device Charging", "App-Switch Tempo",
    "Stress / Fatigue", "Boredom / Habit",
    "Strict Posture", "Urge Intensity",
    "Short-Form Video", "Infinite Feeds",
]

# java.util.Calendar DAY_OF_WEEK: SUNDAY=1..SATURDAY=7
CAL_SUNDAY = 1
CAL_SATURDAY = 7


def python_weekday_to_java_cal(dt: datetime) -> int:
    """Convert Python weekday (Mon=0..Sun=6) to java.util.Calendar (Sun=1..Sat=7)."""
    return ((dt.weekday() + 1) % 7) + 1


def infer_context_state(
    hour_of_day: int,
    day_of_week: int,
    is_charging: bool,
    app_switch_count_5m: int,
    gap_minutes: float,
    is_dnd_active: bool = False,
) -> str:
    """Exact mirror of DeviceContextClassifier.inferContextState."""
    is_late_night = hour_of_day >= 22 or hour_of_day <= 4
    is_weekday = day_of_week != CAL_SATURDAY and day_of_week != CAL_SUNDAY

    if is_late_night and is_charging:
        return "LATE_NIGHT_CHARGING"
    if app_switch_count_5m >= 4:
        return "RAPID_APP_HOPPING"
    if 0.5 <= gap_minutes <= 20.0:
        return "POST_SESSION_REBOUND"
    if 5 <= hour_of_day <= 8:
        return "MORNING_WAKEUP"
    if hour_of_day >= 20 or hour_of_day <= 4:
        return "EVENING_WINDDOWN"
    if is_weekday and 9 <= hour_of_day <= 17 and (is_dnd_active or app_switch_count_5m <= 1):
        return "WORK_FOCUS"
    return "MIDDAY_BREAK"


def encode_features(event: dict, rolling_7d_urge_rate: float = 0.5) -> List[float]:
    """Exact mirror of FeatureEncoder.encode() & encodeRaw() in UrgeNeuralEngine.kt."""
    hour = max(0, min(23, int(event["hourOfDay"])))
    dow = int(event["dayOfWeek"])
    gap_minutes = float(event["gapMinutes"])
    burst_60m = int(event["burst60m"])
    session_dur = int(event["sessionDurationSeconds"])
    is_charging = bool(event["isCharging"])
    app_switches = int(event["appSwitchCount5m"])
    trigger = str(event.get("trigger", "AUTO_SIGNAL"))
    strict_mode = bool(event.get("strictModeActive", False))
    urge_intensity = int(event.get("urgeIntensity", 3))
    target_pkg = str(event.get("targetPackage", "")).lower()

    ctx = event.get("contextState")
    if ctx not in CONTEXT_STATES:
        ctx = infer_context_state(hour, dow, is_charging, app_switches, gap_minutes)

    v = [0.0] * 24
    hour_angle = 2.0 * math.pi * (hour / 24.0)
    dow_idx = max(0, min(6, dow - 1))
    dow_angle = 2.0 * math.pi * (dow_idx / 7.0)

    # 0..5: Temporal cyclic & circadian indicators
    v[0] = math.sin(hour_angle)
    v[1] = math.cos(hour_angle)
    v[2] = math.sin(dow_angle)
    v[3] = math.cos(dow_angle)
    v[4] = 1.0 if dow in (CAL_SATURDAY, CAL_SUNDAY) else 0.0
    v[5] = 1.0 if (hour >= 23 or hour <= 3) else 0.0

    # 6..9: Behavioral cadence & rolling habit pressure
    v[6] = max(0.0, min(1.0, math.log1p(max(0.0, gap_minutes)) / math.log1p(1440.0)))
    v[7] = max(0.0, min(1.0, burst_60m / 10.0))
    v[8] = max(0.0, min(1.0, math.log1p(max(0, session_dur)) / math.log1p(7200.0)))
    v[9] = max(0.0, min(1.0, float(rolling_7d_urge_rate)))

    # 10..15: Context state one-hot (MIDDAY_BREAK is baseline)
    ctx_map = {
        "LATE_NIGHT_CHARGING": 10,
        "RAPID_APP_HOPPING": 11,
        "POST_SESSION_REBOUND": 12,
        "WORK_FOCUS": 13,
        "EVENING_WINDDOWN": 14,
        "MORNING_WAKEUP": 15,
    }
    if ctx in ctx_map:
        v[ctx_map[ctx]] = 1.0

    # 16..17: Device signals
    v[16] = 1.0 if is_charging else 0.0
    v[17] = max(0.0, min(1.0, app_switches / 8.0))

    # 18..19: Optional check-in mood clusters
    if trigger in ("STRESS", "PROCRASTINATION", "FATIGUE"):
        v[18] = 1.0
    elif trigger in ("BOREDOM", "HABIT_LOOP", "LONELINESS"):
        v[19] = 1.0

    # 20..21: Protection posture & intensity
    v[20] = 1.0 if strict_mode else 0.0
    v[21] = max(0, min(4, urge_intensity - 1)) / 4.0

    # 22..23: Target app archetype
    is_short_form = any(k in target_pkg for k in ("instagram", "youtube", "musically", "trill", "snapchat"))
    if is_short_form:
        v[22] = 1.0
    elif target_pkg.strip():
        v[23] = 1.0

    return v


# ---------------------------------------------------------------------------
# PatternHourlyEngine Mirror
# ---------------------------------------------------------------------------

def round_half_up_kotlin(val: float) -> int:
    return int(round(val))


def compute_baseline_percent(base_count: float) -> int:
    safe = max(0.0, float(base_count))
    pct = round(6.0 + 76.0 * (1.0 - math.exp(-safe / 2.5)))
    return max(6, min(82, int(pct)))


def compute_live_delta_percent(is_pattern_active: bool, base_count: float, live_count: int) -> int:
    if live_count <= 0:
        return 0
    if is_pattern_active:
        if float(live_count) <= base_count:
            return 0
        excess = float(live_count) - float(base_count)
        denom = max(float(base_count), 1.5)
        return max(0, int(round(25.0 * (1.0 - math.exp(-excess / denom)))))
    return max(0, int(round(35.0 * (1.0 - math.exp(-float(live_count) / 2.5)))))


def compute_upper_bound(base_count: float, base_dev: float) -> float:
    safe_base = max(0.0, float(base_count))
    safe_dev = max(0.0, float(base_dev))
    margin = max(2.0 * safe_dev, 1.5 * math.sqrt(safe_base), 2.0)
    return safe_base + margin


def date_key_to_epoch_day(date_key: str) -> int:
    parts = date_key.split("-")
    if len(parts) != 3:
        return 0
    y_orig, m, d = int(parts[0]), int(parts[1]), int(parts[2])
    y = y_orig - (1 if m <= 2 else 0)
    era = (y if y >= 0 else y - 399) // 400
    yoe = y - era * 400
    doy = (153 * (m + (-3 if m > 2 else 9)) + 2) // 5 + d - 1
    doe = yoe * 365 + yoe // 4 - yoe // 100 + doy
    return era * 146097 + doe - 719468


@dataclass
class CandidateDay:
    date_key: str
    count: int
    context_name: str = "MIDDAY_BREAK"


@dataclass
class ContextShiftCandidate:
    date_key: str
    context_name: str


@dataclass
class RecentUrgeEpisode:
    timestamp_ms: int
    slot_key: str
    source: str
    target_package: str
    context_name: str
    trigger: str


@dataclass
class HourlyPatternSlot:
    hour: int
    base_count: float = 0.0
    base_dev: float = 0.0
    is_pattern_active: bool = False
    pattern_days: int = 0
    context_weights: Dict[str, float] = field(default_factory=dict)
    surge_candidates: List[CandidateDay] = field(default_factory=list)
    escalation_candidates: List[CandidateDay] = field(default_factory=list)
    context_shift_candidates: List[ContextShiftCandidate] = field(default_factory=list)

    def dominant_context(self) -> Optional[str]:
        if not self.context_weights:
            return None
        return max(self.context_weights.items(), key=lambda kv: kv[1])[0]


class PatternHourlyEngineMirror:
    """Exact Python mirror of PatternHourlyEngine.kt (UTC by default for deterministic parity)."""

    def __init__(self, tz_offset_minutes: int = 0) -> None:
        self.tz_offset_minutes = tz_offset_minutes
        self.local_tz = timezone(timedelta(minutes=tz_offset_minutes))
        self.slots: List[HourlyPatternSlot] = [HourlyPatternSlot(h) for h in range(24)]
        self.active_slot_key: Optional[str] = None
        self.active_date_key: Optional[str] = None
        self.active_hour: int = -1
        self.live_count: int = 0
        self.was_device_active: bool = False
        self.live_context_counts: Dict[str, int] = {}
        self.live_trigger_counts: Dict[str, int] = {}
        self.consolidated_slot_keys: List[str] = []
        self.consolidated_slot_set: Set[str] = set()
        self.active_day_keys: List[str] = []
        self.active_day_set: Set[str] = set()
        self.recent_episodes: List[RecentUrgeEpisode] = []

    def is_calibrating(self) -> bool:
        return len(self.active_day_keys) < CALIBRATING_ACTIVE_DAYS_REQUIRED

    def _resolve_local_slot(self, ts_ms: int) -> Tuple[str, int, str]:
        dt = datetime.fromtimestamp(ts_ms / 1000.0, tz=self.local_tz)
        date_key = dt.strftime("%Y-%m-%d")
        hour = dt.hour
        return date_key, hour, f"{date_key}#{hour:02d}"

    def _record_active_day(self, date_key: str) -> None:
        if date_key not in self.active_day_set:
            self.active_day_set.add(date_key)
            self.active_day_keys.append(date_key)
            while len(self.active_day_keys) > MAX_ACTIVE_DAYS_TRACKED:
                oldest = self.active_day_keys.pop(0)
                self.active_day_set.discard(oldest)

    def _prune_slot_candidates(self, slot: HourlyPatternSlot, current_date_key: str) -> None:
        cur_day = date_key_to_epoch_day(current_date_key)
        slot.surge_candidates = [
            c for c in slot.surge_candidates if (cur_day - date_key_to_epoch_day(c.date_key)) <= ROLLING_WINDOW_DAYS
        ]
        slot.escalation_candidates = [
            c for c in slot.escalation_candidates if (cur_day - date_key_to_epoch_day(c.date_key)) <= ROLLING_WINDOW_DAYS
        ]
        slot.context_shift_candidates = [
            c for c in slot.context_shift_candidates if (cur_day - date_key_to_epoch_day(c.date_key)) <= ROLLING_WINDOW_DAYS
        ]

    @staticmethod
    def _upsert_candidate(cand_list: List[CandidateDay], date_key: str, count: int, ctx_name: str) -> None:
        for idx, prev in enumerate(cand_list):
            if prev.date_key == date_key:
                cand_list[idx] = CandidateDay(date_key, max(prev.count, count), ctx_name)
                return
        cand_list.append(CandidateDay(date_key, count, ctx_name))

    @staticmethod
    def _normalize_weights(dest: Dict[str, float], src: Dict[str, float]) -> None:
        total = sum(src.values())
        dest.clear()
        if total <= 0.0:
            return
        for k, w in src.items():
            norm = w / total
            if norm >= 0.01:
                dest[k] = norm
        pruned_total = sum(dest.values())
        if pruned_total > 0.0:
            for k in list(dest.keys()):
                dest[k] /= pruned_total

    def _consolidate_slot(
        self,
        slot_key: str,
        date_key: str,
        hour: int,
        actual_count: int,
        device_was_active: bool,
        observed_contexts: Dict[str, int],
    ) -> None:
        if slot_key in self.consolidated_slot_set:
            return
        self.consolidated_slot_set.add(slot_key)
        self.consolidated_slot_keys.append(slot_key)
        while len(self.consolidated_slot_keys) > MAX_CONSOLIDATED_SLOT_HISTORY:
            oldest = self.consolidated_slot_keys.pop(0)
            self.consolidated_slot_set.discard(oldest)

        slot = self.slots[hour]
        self._prune_slot_candidates(slot, date_key)

        dominant_obs = max(observed_contexts.items(), key=lambda kv: kv[1])[0] if observed_contexts else None

        if not slot.is_pattern_active:
            if actual_count > 0:
                ctx_name = dominant_obs or "MIDDAY_BREAK"
                self._upsert_candidate(slot.surge_candidates, date_key, actual_count, ctx_name)
                if len(slot.surge_candidates) >= PROMOTION_REQUIRED_DAYS:
                    avg = sum(c.count for c in slot.surge_candidates) / len(slot.surge_candidates)
                    slot.base_count = avg * PROMOTION_RAMP_FACTOR
                    slot.base_dev = sum(abs(c.count - avg) for c in slot.surge_candidates) / len(slot.surge_candidates)
                    slot.is_pattern_active = True
                    slot.pattern_days += len(slot.surge_candidates)
                    counts: Dict[str, float] = {}
                    for c in slot.surge_candidates:
                        counts[c.context_name] = counts.get(c.context_name, 0.0) + 1.0
                    self._normalize_weights(slot.context_weights, counts)
                    slot.surge_candidates.clear()
            return

        if actual_count == 0:
            if not device_was_active:
                return
            slot.base_count *= CLEAN_ACTIVE_HOUR_DECAY
            slot.base_dev *= CLEAN_ACTIVE_HOUR_DECAY
            if slot.base_count < DEMOTION_THRESHOLD:
                slot.is_pattern_active = False
                slot.base_count = 0.0
                slot.base_dev = 0.0
                slot.escalation_candidates.clear()
                slot.context_shift_candidates.clear()
            return

        prev_base = slot.base_count
        upper_bound = compute_upper_bound(prev_base, slot.base_dev)
        slot.pattern_days += 1

        if float(actual_count) > upper_bound:
            slot.base_count = (1.0 - SURGE_CLAMP_EMA_ALPHA) * prev_base + SURGE_CLAMP_EMA_ALPHA * upper_bound
            slot.base_dev = (1.0 - SURGE_CLAMP_EMA_ALPHA) * slot.base_dev + SURGE_CLAMP_EMA_ALPHA * abs(
                upper_bound - prev_base
            )
            ctx_name = dominant_obs or slot.dominant_context() or "MIDDAY_BREAK"
            self._upsert_candidate(slot.escalation_candidates, date_key, actual_count, ctx_name)
            if len(slot.escalation_candidates) >= ESCALATION_REQUIRED_DAYS:
                avg_spike = sum(c.count for c in slot.escalation_candidates) / len(slot.escalation_candidates)
                ramped = avg_spike * PROMOTION_RAMP_FACTOR
                slot.base_count = ramped if ramped > slot.base_count else slot.base_count + (avg_spike - slot.base_count) * 0.5
                slot.base_dev = max(
                    0.5,
                    sum(abs(c.count - avg_spike) for c in slot.escalation_candidates) / len(slot.escalation_candidates),
                )
                slot.escalation_candidates.clear()
        else:
            slot.base_dev = (1.0 - NORMAL_EMA_ALPHA) * slot.base_dev + NORMAL_EMA_ALPHA * abs(actual_count - prev_base)
            slot.base_count = (1.0 - NORMAL_EMA_ALPHA) * prev_base + NORMAL_EMA_ALPHA * float(actual_count)

        if dominant_obs:
            if not slot.context_weights:
                slot.context_weights[dominant_obs] = 1.0
            else:
                ctx_match = slot.context_weights.get(dominant_obs, 0.0)
                if ctx_match >= CONTEXT_MATCH_THRESHOLD:
                    updated = {
                        st: (1.0 - NORMAL_EMA_ALPHA) * w + NORMAL_EMA_ALPHA * (1.0 if st == dominant_obs else 0.0)
                        for st, w in slot.context_weights.items()
                    }
                    if dominant_obs not in updated:
                        updated[dominant_obs] = NORMAL_EMA_ALPHA
                    self._normalize_weights(slot.context_weights, updated)
                    slot.context_shift_candidates = [
                        c for c in slot.context_shift_candidates if c.context_name != dominant_obs
                    ]
                else:
                    if not any(
                        c.date_key == date_key and c.context_name == dominant_obs
                        for c in slot.context_shift_candidates
                    ):
                        slot.context_shift_candidates.append(ContextShiftCandidate(date_key, dominant_obs))
                    distinct_days = {
                        c.date_key for c in slot.context_shift_candidates if c.context_name == dominant_obs
                    }
                    if len(distinct_days) >= CONTEXT_SHIFT_REQUIRED_DAYS:
                        updated = {st: w * 0.45 for st, w in slot.context_weights.items()}
                        updated[dominant_obs] = updated.get(dominant_obs, 0.0) + 0.55
                        self._normalize_weights(slot.context_weights, updated)
                        slot.context_shift_candidates = [
                            c for c in slot.context_shift_candidates if c.context_name != dominant_obs
                        ]

    def _advance_to_slot(self, new_date_key: str, new_hour: int, new_slot_key: str) -> None:
        if self.active_slot_key is None:
            self.active_slot_key = new_slot_key
            self.active_date_key = new_date_key
            self.active_hour = new_hour
            self.live_count = 0
            self.was_device_active = False
            self.live_context_counts.clear()
            self.live_trigger_counts.clear()
            return
        if self.active_slot_key == new_slot_key:
            return
        if self.active_date_key is not None and 0 <= self.active_hour <= 23:
            self._consolidate_slot(
                self.active_slot_key,
                self.active_date_key,
                self.active_hour,
                self.live_count,
                self.was_device_active,
                dict(self.live_context_counts),
            )
        self.active_slot_key = new_slot_key
        self.active_date_key = new_date_key
        self.active_hour = new_hour
        self.live_count = 0
        self.was_device_active = False
        self.live_context_counts.clear()
        self.live_trigger_counts.clear()

    def advance_to_time(self, now_ms: int) -> None:
        date_key, hour, slot_key = self._resolve_local_slot(now_ms)
        self._advance_to_slot(date_key, hour, slot_key)
        for slot in self.slots:
            self._prune_slot_candidates(slot, date_key)

    def _compute_hour_status(self, slot: HourlyPatternSlot, current_live: int) -> str:
        if self.is_calibrating():
            return "CALIBRATING"
        if not slot.is_pattern_active:
            return "OUT_OF_PATTERN_SURGE" if current_live > 0 else "BELOW_PATTERN"
        upper = compute_upper_bound(slot.base_count, slot.base_dev)
        if float(current_live) > upper:
            return "ACTIVE_HOUR_SURGE"
        if current_live == 0 or float(current_live) < slot.base_count:
            return "BELOW_PATTERN"
        return "IN_PATTERN"

    @staticmethod
    def is_non_compulsive_utility_open(event: dict, monitored: Set[str]) -> bool:
        was_blocked = event["outcome"] == "BLOCKED"
        was_borrow = "impulse borrow" in event.get("note", "").lower()
        if was_blocked or was_borrow:
            return False
        if event["source"] in ("MANUAL_JOURNAL", "BOOTSTRAP"):
            return False
        pkg = event.get("targetPackage", "").lower().strip()
        if not pkg:
            return True
        if any(pkg.startswith(p) for p in UTILITY_PACKAGE_PREFIXES) or pkg in UTILITY_EXACT_PACKAGES:
            return True
        is_monitored = pkg in monitored or any(k in pkg for k in SHORT_FORM_PACKAGE_KEYWORDS)
        if not is_monitored:
            return True
        dur = int(event.get("sessionDurationSeconds", 0))
        if 1 <= dur < MIN_COMPULSIVE_SESSION_SECONDS:
            return True
        return False

    def ingest_event(self, event: dict, monitored: Set[str] = DEFAULT_MONITORED_PACKAGES) -> dict:
        ts_ms = int(event["timestampMs"])
        date_key, hour, slot_key = self._resolve_local_slot(ts_ms)
        self._advance_to_slot(date_key, hour, slot_key)
        self.was_device_active = True
        self._record_active_day(date_key)

        slot = self.slots[hour]
        outcome = event["outcome"]
        ctx = event.get("contextState")
        if ctx not in CONTEXT_STATES:
            ctx = infer_context_state(
                int(event["hourOfDay"]),
                int(event["dayOfWeek"]),
                bool(event["isCharging"]),
                int(event["appSwitchCount5m"]),
                float(event["gapMinutes"]),
            )

        if outcome not in POSITIVE_OUTCOMES:
            return {
                "counted": False,
                "filteredAsUtility": False,
                "deduplicatedWithRecent": False,
                "statusAtIngest": self._compute_hour_status(slot, self.live_count),
            }

        if self.is_non_compulsive_utility_open(event, monitored):
            return {
                "counted": False,
                "filteredAsUtility": True,
                "deduplicatedWithRecent": False,
                "statusAtIngest": self._compute_hour_status(slot, self.live_count),
            }

        cutoff = ts_ms - (DEDUP_WINDOW_MS * 2)
        self.recent_episodes = [ep for ep in self.recent_episodes if ep.timestamp_ms >= cutoff]

        is_manual = event["source"] == "MANUAL_JOURNAL"
        is_auto = event["source"] == "AUTO_BACKGROUND"
        dup = None
        if is_manual or is_auto:
            pkg = event.get("targetPackage", "")
            for ep in reversed(self.recent_episodes):
                within_5m = abs(ts_ms - ep.timestamp_ms) <= DEDUP_WINDOW_MS
                opp = (is_manual and ep.source == "AUTO_BACKGROUND") or (is_auto and ep.source == "MANUAL_JOURNAL")
                compat = (not pkg) or (not ep.target_package) or (pkg.lower() == ep.target_package.lower())
                if within_5m and opp and compat:
                    dup = ep
                    break

        if dup is not None:
            trig = event.get("trigger", "AUTO_SIGNAL")
            if trig != "AUTO_SIGNAL" and trig:
                self.live_trigger_counts[trig] = self.live_trigger_counts.get(trig, 0) + 1
            if not self.live_context_counts:
                self.live_context_counts[ctx] = 1
            return {
                "counted": False,
                "filteredAsUtility": False,
                "deduplicatedWithRecent": True,
                "statusAtIngest": self._compute_hour_status(slot, self.live_count),
            }

        self.live_count += 1
        self.live_context_counts[ctx] = self.live_context_counts.get(ctx, 0) + 1
        trig = event.get("trigger", "AUTO_SIGNAL")
        if trig != "AUTO_SIGNAL" and trig:
            self.live_trigger_counts[trig] = self.live_trigger_counts.get(trig, 0) + 1
        self.recent_episodes.append(
            RecentUrgeEpisode(
                timestamp_ms=ts_ms,
                slot_key=slot_key,
                source=event["source"],
                target_package=event.get("targetPackage", ""),
                context_name=ctx,
                trigger=trig,
            )
        )
        return {
            "counted": True,
            "filteredAsUtility": False,
            "deduplicatedWithRecent": False,
            "statusAtIngest": self._compute_hour_status(slot, self.live_count),
        }

    def rebuild_from_chronological_events(self, events: List[dict], now_ms: int) -> List[dict]:
        sorted_events = sorted(events, key=lambda e: int(e["timestampMs"]))
        results = [self.ingest_event(ev) for ev in sorted_events]
        self.advance_to_time(now_ms)
        return results

    def get_24h_curve(self, now_ms: int) -> List[dict]:
        self.advance_to_time(now_ms)
        date_key, current_hour, slot_key = self._resolve_local_slot(now_ms)
        current_live = self.live_count if self.active_slot_key == slot_key else 0
        out = []
        for h in range(24):
            slot = self.slots[h]
            self._prune_slot_candidates(slot, date_key)
            is_cur = h == current_hour
            hour_live = current_live if is_cur else 0
            base_pct = compute_baseline_percent(slot.base_count)
            delta_pct = compute_live_delta_percent(slot.is_pattern_active, slot.base_count, hour_live) if is_cur else 0
            display_pct = min(LIVE_CAP_PCT, base_pct + delta_pct)
            out.append(
                {
                    "hour": h,
                    "baselinePercent": base_pct,
                    "liveDeltaPercent": delta_pct,
                    "displayPercent": display_pct,
                    "baseCount": round(slot.base_count, 5),
                    "baseDev": round(slot.base_dev, 5),
                    "isPatternActive": slot.is_pattern_active,
                    "dominantContext": slot.dominant_context(),
                }
            )
        return out


# ---------------------------------------------------------------------------
# Pure-Python Mirror of UrgeNeuralNetwork (24 -> 16 -> 8 -> 1 MLP)
# ---------------------------------------------------------------------------

def _leaky_relu(x: float) -> float:
    return x if x > 0.0 else 0.01 * x


def _leaky_relu_deriv(x: float) -> float:
    return 1.0 if x > 0.0 else 0.01


def _sigmoid(x: float) -> float:
    clamped = max(-30.0, min(30.0, x))
    return 1.0 / (1.0 + math.exp(-clamped))


class UrgeNeuralNetworkMirror:
    """Exact Python mirror of UrgeNeuralNetwork (24 -> 16 -> 8 -> 1, LeakyReLU + Sigmoid + Adam)."""

    def __init__(self, input_size: int = 24, h1_size: int = 16, h2_size: int = 8, seed: int = 42) -> None:
        self.input_size = input_size
        self.h1_size = h1_size
        self.h2_size = h2_size
        self.rng = random.Random(seed)
        self.adam_step = 0
        self.reset_weights()

    def reset_weights(self) -> None:
        std1 = math.sqrt(2.0 / self.input_size)
        std2 = math.sqrt(2.0 / self.h1_size)
        std3 = math.sqrt(1.0 / self.h2_size)

        self.wIH = [[self.rng.gauss(0.0, std1) for _ in range(self.h1_size)] for _ in range(self.input_size)]
        self.bH1 = [0.0] * self.h1_size
        self.wH1H2 = [[self.rng.gauss(0.0, std2) for _ in range(self.h2_size)] for _ in range(self.h1_size)]
        self.bH2 = [0.0] * self.h2_size
        self.wHO = [[self.rng.gauss(0.0, std3)] for _ in range(self.h2_size)]
        self.bO = [0.0]

        self.mWIH = [[0.0] * self.h1_size for _ in range(self.input_size)]
        self.vWIH = [[0.0] * self.h1_size for _ in range(self.input_size)]
        self.mBH1 = [0.0] * self.h1_size
        self.vBH1 = [0.0] * self.h1_size
        self.mWH1H2 = [[0.0] * self.h2_size for _ in range(self.h1_size)]
        self.vWH1H2 = [[0.0] * self.h2_size for _ in range(self.h1_size)]
        self.mBH2 = [0.0] * self.h2_size
        self.vBH2 = [0.0] * self.h2_size
        self.mWHO = [[0.0] for _ in range(self.h2_size)]
        self.vWHO = [[0.0] for _ in range(self.h2_size)]
        self.mBO = [0.0]
        self.vBO = [0.0]
        self.adam_step = 0

    def forward(self, x: List[float]) -> float:
        h1 = [
            _leaky_relu(self.bH1[j] + sum(x[i] * self.wIH[i][j] for i in range(self.input_size)))
            for j in range(self.h1_size)
        ]
        h2 = [
            _leaky_relu(self.bH2[k] + sum(h1[j] * self.wH1H2[j][k] for j in range(self.h1_size)))
            for k in range(self.h2_size)
        ]
        out_sum = self.bO[0] + sum(h2[k] * self.wHO[k][0] for k in range(self.h2_size))
        return _sigmoid(out_sum)

    def train_batch(self, batch: List[Tuple[List[float], float, float]], lr: float, l2_lambda: float) -> Tuple[float, float]:
        gWIH = [[0.0] * self.h1_size for _ in range(self.input_size)]
        gBH1 = [0.0] * self.h1_size
        gWH1H2 = [[0.0] * self.h2_size for _ in range(self.h1_size)]
        gBH2 = [0.0] * self.h2_size
        gWHO = [[0.0] for _ in range(self.h2_size)]
        gBO = [0.0]

        batch_loss = 0.0
        weight_total = 0.0

        for x, target, w in batch:
            w = max(0.05, w)
            weight_total += w

            z1 = [self.bH1[j] + sum(x[i] * self.wIH[i][j] for i in range(self.input_size)) for j in range(self.h1_size)]
            a1 = [_leaky_relu(v) for v in z1]

            z2 = [self.bH2[k] + sum(a1[j] * self.wH1H2[j][k] for j in range(self.h1_size)) for k in range(self.h2_size)]
            a2 = [_leaky_relu(v) for v in z2]

            z_out = self.bO[0] + sum(a2[k] * self.wHO[k][0] for k in range(self.h2_size))
            y_hat = max(1e-6, min(1.0 - 1e-6, _sigmoid(z_out)))

            batch_loss += w * -(target * math.log(y_hat) + (1.0 - target) * math.log(1.0 - y_hat))

            d_out = (y_hat - target) * w
            gBO[0] += d_out
            d_a2 = [0.0] * self.h2_size
            for k in range(self.h2_size):
                gWHO[k][0] += a2[k] * d_out
                d_a2[k] = d_out * self.wHO[k][0]

            d_z2 = [0.0] * self.h2_size
            for k in range(self.h2_size):
                d_z2[k] = d_a2[k] * _leaky_relu_deriv(z2[k])
                gBH2[k] += d_z2[k]

            d_a1 = [0.0] * self.h1_size
            for j in range(self.h1_size):
                s = 0.0
                for k in range(self.h2_size):
                    gWH1H2[j][k] += a1[j] * d_z2[k]
                    s += d_z2[k] * self.wH1H2[j][k]
                d_a1[j] = s

            for j in range(self.h1_size):
                d_z1 = d_a1[j] * _leaky_relu_deriv(z1[j])
                gBH1[j] += d_z1
                for i in range(self.input_size):
                    gWIH[i][j] += x[i] * d_z1

        inv_w = 1.0 / max(1e-4, weight_total)
        self.adam_step += 1
        beta1, beta2, eps = 0.9, 0.999, 1e-8
        bc1 = 1.0 - (beta1 ** self.adam_step)
        bc2 = 1.0 - (beta2 ** self.adam_step)

        def update_vec(param: List[float], grad: List[float], m: List[float], v: List[float], apply_l2: bool) -> None:
            for i in range(len(param)):
                g = grad[i] * inv_w + (l2_lambda * param[i] if apply_l2 else 0.0)
                m[i] = beta1 * m[i] + (1.0 - beta1) * g
                v[i] = beta2 * v[i] + (1.0 - beta2) * g * g
                m_hat = m[i] / bc1
                v_hat = v[i] / bc2
                param[i] -= lr * m_hat / (math.sqrt(v_hat) + eps)

        for i in range(self.input_size):
            update_vec(self.wIH[i], gWIH[i], self.mWIH[i], self.vWIH[i], True)
        update_vec(self.bH1, gBH1, self.mBH1, self.vBH1, False)

        for j in range(self.h1_size):
            update_vec(self.wH1H2[j], gWH1H2[j], self.mWH1H2[j], self.vWH1H2[j], True)
        update_vec(self.bH2, gBH2, self.mBH2, self.vBH2, False)

        for k in range(self.h2_size):
            update_vec(self.wHO[k], gWHO[k], self.mWHO[k], self.vWHO[k], True)
        update_vec(self.bO, gBO, self.mBO, self.vBO, False)

        return batch_loss, weight_total

    def to_weights_dict(self) -> dict:
        return {
            "adamStep": self.adam_step,
            "wIH": [[round(v, 7) for v in row] for row in self.wIH],
            "bH1": [round(v, 7) for v in self.bH1],
            "wH1H2": [[round(v, 7) for v in row] for row in self.wH1H2],
            "bH2": [round(v, 7) for v in self.bH2],
            "wHO": [[round(v, 7) for v in row] for row in self.wHO],
            "bO": [round(v, 7) for v in self.bO],
        }
