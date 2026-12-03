from dotenv import load_dotenv
load_dotenv('.env')
import os, parser as P, ai

def run_tests():
    print("=== 1. SITUATIONSHIP EVALUATION ===")
    with open('tests/data/situationship_chat.txt', 'r', encoding='utf-8') as f:
        s_msgs = P.parse('situationship.txt', f.read().encode('utf-8'))
    rep_sit = ai.analyze(s_msgs, 'Alex', 'Maya', 'situationship')
    print("Verdict:", rep_sit.headline_verdict)
    print("Lens:", rep_sit.lens_used)
    print("Alex Traits:", {e.trait_key: e.level for e in rep_sit.person_a_profile.trait_evaluations})
    print("Alex Top Patterns:", [p.behavior_label for p in rep_sit.person_a_profile.top_patterns])
    for p in rep_sit.person_a_profile.top_patterns:
        print(f"  Pattern: {p.behavior_label} (Count: {p.count})")
        for ev in p.evidence[:2]:
            print(f"    [Msg #{ev.message_index}] \"{ev.quote}\" - Why: {ev.why_it_matters[:60]}")

    print("\n=== 2. SPOUSES EVALUATION ===")
    with open('tests/data/spouses_chat.txt', 'r', encoding='utf-8') as f:
        sp_msgs = P.parse('spouses.txt', f.read().encode('utf-8'))
    rep_sp = ai.analyze(sp_msgs, 'Tariq', 'Sarah', 'spouses')
    print("Verdict:", rep_sp.headline_verdict)
    print("Lens:", rep_sp.lens_used)
    print("Tariq Traits:", {e.trait_key: e.level for e in rep_sp.person_a_profile.trait_evaluations})
    print("Sarah Traits:", {e.trait_key: e.level for e in rep_sp.person_b_profile.trait_evaluations})
    for p in rep_sp.person_a_profile.top_patterns:
        print(f"  Pattern: {p.behavior_label} (Count: {p.count})")
        for ev in p.evidence[:2]:
            print(f"    [Msg #{ev.message_index}] \"{ev.quote}\" - Why: {ev.why_it_matters[:60]}")

    print("\n=== 3. HEALTHY FRIENDS EVALUATION ===")
    with open('tests/data/friends_chat.txt', 'r', encoding='utf-8') as f:
        fr_msgs = P.parse('friends.txt', f.read().encode('utf-8'))
    rep_fr = ai.analyze(fr_msgs, 'Zayn', 'Bilal', 'friends')
    print("Verdict:", rep_fr.headline_verdict)
    print("Lens:", rep_fr.lens_used)
    print("Zayn Traits:", {e.trait_key: e.level for e in rep_fr.person_a_profile.trait_evaluations})
    print("Bilal Traits:", {e.trait_key: e.level for e in rep_fr.person_b_profile.trait_evaluations})
    
    # Check for diagnosis or clinical words in outputs
    forbidden = ["narcissist", "abuser", "borderline", "sociopath", "bpd", "npd", "toxic person"]
    all_text = (rep_sit.model_dump_json() + rep_sp.model_dump_json() + rep_fr.model_dump_json()).lower()
    found_forbidden = [w for w in forbidden if w in all_text]
    print("\nForbidden Clinical Diagnosis Check:", "CLEAN (0 found)" if not found_forbidden else f"FAILED: {found_forbidden}")

if __name__ == "__main__":
    run_tests()
