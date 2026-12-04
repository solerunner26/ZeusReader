#!/usr/bin/env python3
"""Build android/app/src/main/assets/dictionaries/zeus_dictionary.db.

Inputs (downloaded once, not committed):
  --wordnet  folder of Princeton WordNet 3.1 (data.*, index.*, *.exc), e.g. nltk_data wordnet31.zip
  --hindi    kaikki.org-dictionary-Hindi.jsonl     (https://kaikki.org/dictionary/Hindi/)
  --gujarati kaikki.org-dictionary-Gujarati.jsonl  (https://kaikki.org/dictionary/Gujarati/)

Tables (schema kept compatible with OfflineDictionaryRepository):
  en_entries(lemma, pos, sense_index, definition, example)  -- WordNet, ≤5 senses per lemma+pos
  en_forms(form, lemma)                                     -- irregular forms (WordNet *.exc)
  bi_entries(en_lemma, target_lang, pos, gloss, transliteration, source)  -- English -> हिन्दी / ગુજરાતી
  in_entries(word, lang, pos, gloss, transliteration)       -- हिन्दी / ગુજરાતી word -> English meaning
Licences: WordNet licence (Princeton); Wiktionary CC BY-SA 4.0 via kaikki.org.
"""
import argparse, json, os, re, sqlite3, datetime
from collections import defaultdict

POS = {"noun": "n", "verb": "v", "adj": "a", "adv": "r"}
POS_NAME = {"n": "noun", "v": "verb", "a": "adjective", "s": "adjective", "r": "adverb"}
MAX_SENSES = 4


def parse_wordnet(folder):
    """Returns (sense rows, synonym pairs from each lemma's first two senses)."""
    entries = []
    synonyms = set()
    for pos in POS:
        data = {}
        with open(os.path.join(folder, f"data.{pos}"), encoding="latin-1") as f:
            for line in f:
                if line.startswith("  "):
                    continue
                head, _, gloss = line.partition(" | ")
                ht = head.split()
                off = ht[0]
                w_cnt = int(ht[3], 16)
                members = [ht[4 + 2 * i].replace("_", " ") for i in range(w_cnt)]
                members = [re.sub(r"\(.*\)$", "", m) for m in members]
                gloss = gloss.strip()
                parts = [p.strip() for p in re.split(r';\s*(?=")', gloss)]
                definition = parts[0].rstrip(";").strip()
                example = ""
                for p in parts[1:]:
                    m = re.match(r'"([^"]+)"', p)
                    if m:
                        example = m.group(1)
                        break
                data[off] = (definition, example, members)
        with open(os.path.join(folder, f"index.{pos}"), encoding="latin-1") as f:
            for line in f:
                if line.startswith("  "):
                    continue
                t = line.split()
                lemma = t[0].replace("_", " ")
                p_cnt = int(t[3])
                offsets = t[4 + p_cnt + 2:]
                for i, off in enumerate(offsets[:MAX_SENSES]):
                    d = data.get(off)
                    if d and d[0]:
                        entries.append((lemma, POS_NAME[POS[pos]], i, d[0], d[1]))
                        if i < 2:
                            for m in d[2]:
                                if m.lower() != lemma.lower():
                                    synonyms.add((lemma, m))
    capped, per = [], defaultdict(int)
    for lemma, m in sorted(synonyms, key=lambda x: (x[0], " " in x[1], x[1])):
        if per[lemma] < 4:
            per[lemma] += 1
            capped.append((lemma, m))
    return entries, capped


def parse_exceptions(folder):
    forms = set()
    for pos in POS:
        path = os.path.join(folder, f"{pos}.exc")
        if not os.path.exists(path):
            continue
        with open(path, encoding="latin-1") as f:
            for line in f:
                t = line.split()
                if len(t) >= 2:
                    for base in t[1:]:
                        forms.add((t[0].replace("_", " "), base.replace("_", " ")))
    return sorted(forms)


SKIP_TAGS = {"form-of", "alt-of", "abbreviation", "misspelling", "obsolete", "archaic"}


def clean_gloss(g):
    g = re.sub(r"\([^)]*\)", "", g)
    g = re.sub(r"\s+", " ", g).strip(" .;:")
    return g


def english_keys(gloss, pos):
    keys = []
    for part in re.split(r"[;,]", clean_gloss(gloss)):
        p = part.strip().lower()
        if pos == "verb" and p.startswith("to "):
            p = p[3:]
        for art in ("a ", "an ", "the "):
            if p.startswith(art):
                p = p[len(art):]
        p = p.strip(" .'\"")
        if p and len(p.split()) <= 3 and re.fullmatch(r"[a-z][a-z' -]*", p):
            keys.append(p)
    return keys


def parse_kaikki(path, lang):
    """Returns (native -> English) rows and (English -> native) candidates."""
    native = []
    reverse = defaultdict(list)  # en -> [(rank, word, pos, translit)]
    with open(path, encoding="utf-8") as f:
        for line in f:
            e = json.loads(line)
            word = e.get("word", "").strip()
            pos = e.get("pos", "")
            if not word or pos in ("name", "character", "symbol", "suffix", "prefix", "romanization"):
                continue
            translit = ""
            for form in e.get("forms", []):
                if "romanization" in form.get("tags", []):
                    translit = form.get("form", "")
                    break
            glosses = []
            for s in e.get("senses", []):
                if SKIP_TAGS & set(s.get("tags", [])):
                    continue
                for g in s.get("glosses", [])[:1]:
                    g = clean_gloss(g)
                    if g and len(g) < 140:
                        glosses.append(g)
            if not glosses:
                continue
            native.append((word, lang, pos, "; ".join(dict.fromkeys(glosses))[:300], translit))
            # Rich entries (many senses, translations, derived terms) are the common, everyday words.
            richness = len(line)
            for sense_rank, g in enumerate(glosses[:4]):
                for key_rank, k in enumerate(english_keys(g, pos)):
                    # Prefer words whose FIRST sense is exactly this English word.
                    score = sense_rank * 3 + key_rank + (0 if k == clean_gloss(g).lower() else 1)
                    reverse[k].append((score, -richness, word, pos, translit))
    return native, reverse


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--wordnet", required=True)
    ap.add_argument("--hindi", required=True)
    ap.add_argument("--gujarati", required=True)
    ap.add_argument("--seed", help="older zeus_dictionary.db whose hand-checked bi_entries come first")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    if os.path.exists(a.out):
        os.remove(a.out)
    db = sqlite3.connect(a.out)
    db.executescript("""
        CREATE TABLE dict_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
        CREATE TABLE en_entries (lemma TEXT NOT NULL, pos TEXT NOT NULL, sense_index INTEGER NOT NULL,
            definition TEXT NOT NULL, example TEXT NOT NULL DEFAULT '', PRIMARY KEY (lemma, pos, sense_index)) WITHOUT ROWID;
        CREATE TABLE en_forms (form TEXT NOT NULL, lemma TEXT NOT NULL, PRIMARY KEY (form, lemma)) WITHOUT ROWID;
        CREATE TABLE en_syn (lemma TEXT NOT NULL, synonym TEXT NOT NULL, PRIMARY KEY (lemma, synonym)) WITHOUT ROWID;
        CREATE TABLE bi_entries (id INTEGER PRIMARY KEY AUTOINCREMENT, en_lemma TEXT NOT NULL, target_lang TEXT NOT NULL,
            pos TEXT NOT NULL, gloss TEXT NOT NULL, transliteration TEXT NOT NULL DEFAULT '', source TEXT NOT NULL);
        CREATE TABLE in_entries (word TEXT NOT NULL, lang TEXT NOT NULL, pos TEXT NOT NULL, gloss TEXT NOT NULL,
            transliteration TEXT NOT NULL DEFAULT '');
    """)
    wn, syn = parse_wordnet(a.wordnet)
    db.executemany("INSERT OR IGNORE INTO en_entries(lemma,pos,sense_index,definition,example) VALUES (?,?,?,?,?)", wn)
    db.executemany("INSERT OR IGNORE INTO en_forms VALUES (?,?)", parse_exceptions(a.wordnet))
    db.executemany("INSERT OR IGNORE INTO en_syn VALUES (?,?)", syn)
    english = {r[0].lower() for r in wn}
    counts = {}
    if a.seed:
        seed = sqlite3.connect(a.seed)
        rows = seed.execute("SELECT en_lemma, target_lang, pos, gloss, transliteration, source FROM bi_entries ORDER BY id").fetchall()
        db.executemany("INSERT INTO bi_entries(en_lemma,target_lang,pos,gloss,transliteration,source) VALUES (?,?,?,?,?,?)", rows)
        seed.close()
    for lang, path in (("hi", a.hindi), ("gu", a.gujarati)):
        native, reverse = parse_kaikki(path, lang)
        db.executemany("INSERT INTO in_entries VALUES (?,?,?,?,?)", native)
        rows = []
        for en, cands in reverse.items():
            seen = set()
            for score, _rich, word, pos, tr in sorted(cands):
                if word in seen:
                    continue
                seen.add(word)
                rows.append((en, lang, pos, word, tr, "Wiktionary"))
                if len(seen) >= 3:
                    break
        db.executemany("INSERT INTO bi_entries(en_lemma,target_lang,pos,gloss,transliteration,source) VALUES (?,?,?,?,?,?)", rows)
        counts[lang] = (len(native), len({r[0] for r in rows}), len({r[0] for r in rows} & english))
    db.executescript("""
        CREATE INDEX idx_bi_lemma_lang ON bi_entries(en_lemma, target_lang);
        CREATE INDEX idx_in_word ON in_entries(word, lang);
    """)
    meta = {
        "english_source": "Princeton WordNet 3.1",
        "bilingual_source": "Wiktionary via kaikki.org (Hindi, Gujarati)",
        "attribution": "WordNet 3.1 © Princeton University (WordNet licence); Wiktionary contributors (CC BY-SA 4.0) via kaikki.org",
        "build_date": datetime.date.today().isoformat(),
    }
    db.executemany("INSERT INTO dict_meta VALUES (?,?)", meta.items())
    db.commit()
    db.execute("VACUUM")
    db.close()
    print("english rows", len(wn), "lemmas", len(english))
    for lang, (n, en_keys, overlap) in counts.items():
        print(lang, "native entries", n, "english keys", en_keys, "keys in wordnet", overlap)
    print("size MB", os.path.getsize(a.out) / 1e6)


if __name__ == "__main__":
    main()
