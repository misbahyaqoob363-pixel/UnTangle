import re, csv, io
PAT = re.compile(r'^\[?(\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}),?\s+(\d{1,2}:\d{2}(?::\d{2})?(?:\s?[APap][Mm])?)\]?\s*(?:-\s*)?([^:]{1,60}?):\s(.*)$')
def parse_whatsapp(text):
    msgs = []
    for line in text.replace('\u200e', '').splitlines():
        m = PAT.match(line)
        if m: msgs.append({"ts": f"{m[1]} {m[2]}", "sender": m[3].strip(), "text": m[4]})
        elif msgs and line.strip(): msgs[-1]["text"] += "\n" + line
    return msgs
def parse_csv(text):
    rows = list(csv.DictReader(io.StringIO(text)))
    if not rows: return []
    keys = {k.lower().strip(): k for k in rows[0]}
    s = next((keys[k] for k in ("sender", "author", "name", "from") if k in keys), None)
    t = next((keys[k] for k in ("message", "text", "content", "body") if k in keys), None)
    d = next((keys[k] for k in ("timestamp", "date", "time", "datetime") if k in keys), None)
    if not (s and t): raise ValueError("CSV needs sender and message columns (e.g. sender,timestamp,message).")
    return [{"ts": r.get(d, "") if d else "", "sender": r[s].strip(), "text": r[t]} for r in rows if r[t]]
def parse(filename, raw):
    text = raw.decode("utf-8-sig", errors="replace")
    msgs = parse_csv(text) if filename.lower().endswith(".csv") else parse_whatsapp(text)
    if len(msgs) < 10: raise ValueError("Fewer than 10 messages parsed. Check the export format.")
    return msgs
