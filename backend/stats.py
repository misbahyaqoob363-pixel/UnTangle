"""Deterministic Conversation Statistics & Analysis (Pass B)
Computes mathematical metrics strictly in code without LLM hallucination.
"""

import re
from datetime import datetime
from collections import defaultdict
from schemas import DeterministicStats, TimelinePoint

DATE_FORMATS = [
    "%d/%m/%Y %H:%M:%S",
    "%d/%m/%Y %H:%M",
    "%m/%d/%Y %H:%M:%S",
    "%m/%d/%Y %H:%M",
    "%d.%m.%Y %H:%M:%S",
    "%d.%m.%Y %H:%M",
    "%d/%m/%y %H:%M:%S",
    "%d/%m/%y %H:%M",
    "%m/%d/%y %H:%M:%S",
    "%m/%d/%y %H:%M",
    "%d/%m/%y %I:%M:%S %p",
    "%d/%m/%y %I:%M %p",
    "%d/%m/%Y %I:%M:%S %p",
    "%d/%m/%Y %I:%M %p",
    "%m/%d/%y %I:%M:%S %p",
    "%m/%d/%y %I:%M %p",
    "%m/%d/%Y %I:%M:%S %p",
    "%m/%d/%Y %I:%M %p"
]

def parse_ts(ts_str: str):
    clean = ts_str.replace('\u202f', ' ').replace('\xa0', ' ').strip()
    for fmt in DATE_FORMATS:
        try:
            return datetime.strptime(clean, fmt)
        except ValueError:
            continue
    m = re.match(r'(\d{1,2})[/.-](\d{1,2})[/.-](\d{2,4}),?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?\s*([APap][Mm])?', clean)
    if m:
        try:
            d, mo, yr, hr, mn, sc, ampm = m.groups()
            year = int(yr)
            if year < 100: year += 2000
            hour = int(hr)
            if ampm:
                if ampm.lower() == 'pm' and hour < 12: hour += 12
                elif ampm.lower() == 'am' and hour == 12: hour = 0
            sec = int(sc) if sc else 0
            return datetime(year, int(mo), int(d), hour, int(mn), sec)
        except Exception:
            pass
    return None

APOLOGY_WORDS = [
    "sorry", "i apologize", "apologies", "my bad", "maaf", "maafi", "shama", "galti ho gayi", "fault meri thi", "mera kasoor"
]
I_PRONOUNS = ["i", "me", "my", "mine", "myself", "main", "mera", "meri", "mere", "mujhe", "mujhse"]
YOU_PRONOUNS = ["you", "your", "yours", "yourself", "tum", "aap", "tera", "teri", "tere", "tumhara", "tumhari", "apka", "apki"]

def compute_deterministic_stats(indexed_messages: list[dict], person_a: str, person_b: str) -> DeterministicStats:
    total = len(indexed_messages)
    if total == 0:
        return DeterministicStats()

    counts = defaultdict(int)
    questions = defaultdict(int)
    apologies = defaultdict(int)
    i_words = defaultdict(int)
    you_words = defaultdict(int)
    late_night = defaultdict(int)
    double_texts = defaultdict(int)
    initiations = defaultdict(int)
    reply_delays = defaultdict(list)
    unanswered = defaultdict(int)

    parsed_msgs = []
    for m in indexed_messages:
        speaker = m["sender"]
        counts[speaker] += 1
        text_lower = m["text"].lower()

        # Apologies
        if any(re.search(r'\b' + re.escape(w) + r'\b', text_lower) for w in APOLOGY_WORDS):
            apologies[speaker] += 1

        # Questions
        if '?' in text_lower or any(re.search(r'\b' + re.escape(w) + r'\b', text_lower) for w in ["what", "why", "how", "kya", "kyun", "kaise"]):
            questions[speaker] += 1

        # Pronouns
        tokens = re.findall(r'\b\w+\b', text_lower)
        for t in tokens:
            if t in I_PRONOUNS: i_words[speaker] += 1
            elif t in YOU_PRONOUNS: you_words[speaker] += 1

        dt = parse_ts(m.get("ts", ""))
        parsed_msgs.append({**m, "dt": dt})
        if dt:
            if dt.hour >= 23 or dt.hour < 5:
                late_night[speaker] += 1

    # Time-based metrics
    for i in range(len(parsed_msgs)):
        curr = parsed_msgs[i]
        curr_speaker = curr["sender"]
        curr_dt = curr.get("dt")

        if i == 0:
            initiations[curr_speaker] += 1
        elif curr_dt and parsed_msgs[i - 1].get("dt"):
            prev = parsed_msgs[i - 1]
            prev_speaker = prev["sender"]
            prev_dt = prev.get("dt")
            diff_hours = (curr_dt - prev_dt).total_seconds() / 3600.0

            if diff_hours >= 4.0:
                initiations[curr_speaker] += 1

            if curr_speaker != prev_speaker:
                delay_mins = (curr_dt - prev_dt).total_seconds() / 60.0
                if 0 <= delay_mins <= 1440:
                    reply_delays[curr_speaker].append(delay_mins)
            else:
                if 0 < (curr_dt - prev_dt).total_seconds() <= 600:
                    double_texts[curr_speaker] += 1

            if diff_hours >= 12.0:
                unanswered[prev_speaker] += 1

    conflict_timeline: list[TimelinePoint] = []
    bucket_size = 50
    for b_idx, start in enumerate(range(0, total, bucket_size)):
        chunk = indexed_messages[start:start + bucket_size]
        friction_tokens = ["no", "never", "always", "stop", "leave", "hurt", "angry", "lie", "liar", "fake", "hate", "sorry", "fault", "galti", "jhoot", "masla", "chup"]
        friction_hits = 0
        for m in chunk:
            tl = m["text"].lower()
            if '!' in tl or '?' in tl or any(w in tl for w in friction_tokens):
                friction_hits += 1
        intensity = min(100, int((friction_hits / len(chunk)) * 100))
        label = f"Msgs {start + 1}-{min(total, start + len(chunk))}"
        conflict_timeline.append(TimelinePoint(
            bucket=label,
            friction_score=intensity,
            message_count=len(chunk)
        ))

    init_total = max(1, sum(initiations.values()))

    avg_delays = {}
    median_delays = {}
    for p in (person_a, person_b):
        delays = sorted(reply_delays[p])
        avg_delays[p] = round(sum(delays) / len(delays), 1) if delays else 0.0
        if not delays:
            median_delays[p] = 0.0
        else:
            mid = len(delays) // 2
            med = (delays[mid - 1] + delays[mid]) / 2.0 if len(delays) % 2 == 0 else delays[mid]
            median_delays[p] = round(med, 1)

    i_vs_you = {}
    for p in (person_a, person_b):
        y_count = max(1, you_words[p])
        i_vs_you[p] = round(i_words[p] / y_count, 2)

    turns_a = max(1, counts[person_a])
    turns_b = max(1, counts[person_b])

    return DeterministicStats(
        total_messages=total,
        share_a=round((counts[person_a] / total) * 100, 1),
        share_b=round((counts[person_b] / total) * 100, 1),
        initiation_a=round((initiations[person_a] / init_total) * 100, 1),
        initiation_b=round((initiations[person_b] / init_total) * 100, 1),
        avg_reply_delay_a=avg_delays[person_a],
        avg_reply_delay_b=avg_delays[person_b],
        median_reply_delay_a=median_delays[person_a],
        median_reply_delay_b=median_delays[person_b],
        question_count_a=questions[person_a],
        question_count_b=questions[person_b],
        apology_count_a=apologies[person_a],
        apology_count_b=apologies[person_b],
        i_vs_you_a=i_vs_you[person_a],
        i_vs_you_b=i_vs_you[person_b],
        late_night_a=round((late_night[person_a] / max(1, counts[person_a])) * 100, 1),
        late_night_b=round((late_night[person_b] / max(1, counts[person_b])) * 100, 1),
        double_text_a=double_texts[person_a],
        double_text_b=double_texts[person_b],
        unanswered_a=unanswered[person_a],
        unanswered_b=unanswered[person_b],
        unanswered_rate_a=round((unanswered[person_a] / turns_a) * 100, 1),
        unanswered_rate_b=round((unanswered[person_b] / turns_b) * 100, 1),
        conflict_timeline=conflict_timeline
    )
