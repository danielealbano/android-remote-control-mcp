"""Keep the regional languages of the app up to date: they hold only the strings whose words differ from their parent
language (Canadian French over French, Hong Kong Chinese over the Traditional Chinese of Taiwan), and Android shows the
parent's translation for every other string.

Usage: python3 -I scripts/translations/regional.py --token-file FILE [--names a,b] CODE...
       python3 -I scripts/translations/regional.py --check CODE...
  --names a,b  decides again only these strings (after their parent translation changed); default: every string
  --check      only lists the strings that still show a word the regional glossary replaces, calls no model
  CODE         a code of REGIONS, or all
A string the model leaves out, or answers with the parent's text, loses its override. After writing, every string the
region shows is checked for the words its glossary replaces (translations/glossary/<code>.csv, "instead of" comments);
the script exits with 1 if one is left.
"""
import argparse
import json
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from translations import (  # noqa: E402
    HERE, LANGUAGES, MAX_TRIES, REGIONS, REPO, SOURCE_SETS, WORK, answer_problems, answer_schema, english,
    existing, names_argument, normalized, plural_forms, read_glossary, render, replaced_words, run_claude,
    strings_file, words_left,
)

CHUNK_SIZE = 300


def system_prompt(code):
    _, parent, region = REGIONS[code]
    _, language, variant, plurals, _ = LANGUAGES[parent]
    glossary = "\n".join(f"- {row['source']}: {row['target']} ({row['developer_comments']})"
                         for row in read_glossary(code))
    text = (HERE / "regional_prompt.txt").read_text(encoding="utf-8")
    return (text.replace("{REGION}", region).replace("{PARENT_LANGUAGE}", language)
            .replace("{PARENT_VARIANT}", variant).replace("{PLURALS}", plurals).replace("{GLOSSARY}", glossary))


def message(code, chunk, parent, found=None):
    keyed = {}
    for entry in chunk:
        item = {"context": entry["context"]}
        if "english_forms" in entry:
            item["english_forms"] = entry["english_forms"]
            item["translation_forms"] = parent[entry["name"]]
        else:
            item["english"] = entry["english"]
            item["translation"] = parent[entry["name"]]
        keyed[entry["name"]] = item
    text = (f"Here are {len(chunk)} strings of the app with their translation. Answer with only the names whose "
            f"translation needs a {REGIONS[code][2]} version.\n\n" + json.dumps(keyed, ensure_ascii=False, indent=1))
    if found:
        text += "\n\nYour previous answer to this list had these problems. Answer again, fixed:\n"
        text += "\n".join(f"- {p}" for p in found)
    return text


def merged(overrides, parent, candidates, answer):
    """[overrides] after the model decided [candidates] again: an answer that differs from the parent's text is the
    override, anything else leaves the parent's text."""
    result = dict(overrides)
    for name in candidates:
        if name in answer and answer[name] != parent[name]:
            result[name] = answer[name]
        else:
            result.pop(name, None)
    return result


def update(token_file, code, names, entries_by_set):
    prompt = system_prompt(code)
    plurals = plural_forms(code)
    parent_code = REGIONS[code][1]
    for source_set in SOURCE_SETS:
        entries = entries_by_set[source_set]
        parent = existing(strings_file(parent_code, source_set))
        target = strings_file(code, source_set)
        overrides = existing(target)
        todo = [e for e in entries if not names or e["name"] in names]
        print(f"  {code} {source_set}: {len(todo)} to decide", flush=True)
        for start in range(0, len(todo), CHUNK_SIZE):
            chunk = todo[start:start + CHUNK_SIZE]
            label = f"{code}-{source_set}{start // CHUNK_SIZE + 1}"
            found = None
            for attempt in range(1, MAX_TRIES + 1):
                answer = normalized(run_claude(token_file, prompt, answer_schema(chunk, plurals, required=False),
                                               message(code, chunk, parent, found), f"{label}-try{attempt}"))
                found = answer_problems(chunk, answer, plurals, required=False)
                print(f"  {label} try {attempt}: {len(answer)} named, {len(found)} problems", flush=True)
                if not found:
                    break
            else:
                raise SystemExit(f"{label}: still wrong after {MAX_TRIES} tries: {found}")
            overrides = merged(overrides, parent, [e["name"] for e in chunk], answer)
        if overrides:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(render(entries, overrides, plurals), encoding="utf-8")
            ET.parse(target)
        elif target.exists():
            target.unlink()
        print(f"  {code} {source_set}: {len(overrides)} overrides in {target.relative_to(REPO)}", flush=True)


def check(code):
    """The strings [code] shows that still hold a word its glossary replaces, as printable lines."""
    words = replaced_words(read_glossary(code))
    lines = []
    for source_set in SOURCE_SETS:
        parent = existing(strings_file(REGIONS[code][1], source_set))
        overrides = existing(strings_file(code, source_set))
        for name, word in words_left(parent, overrides, words):
            lines.append(f"{code} {source_set} {name}: still shows {word}")
    return lines


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--token-file")
    parser.add_argument("--names")
    parser.add_argument("--check", action="store_true")
    parser.add_argument("codes", nargs="+")
    args = parser.parse_args()
    codes = list(REGIONS) if args.codes == ["all"] else args.codes
    unknown = [code for code in codes if code not in REGIONS]
    if unknown:
        raise SystemExit(f"unknown regional codes: {', '.join(unknown)}")
    if not args.check:
        if not args.token_file:
            raise SystemExit("--token-file is needed to update the regional languages")
        entries_by_set = {source_set: english(source_set) for source_set in SOURCE_SETS}
        names = names_argument(args.names, entries_by_set) if args.names else set()
        for code in codes:
            print(f"== {code}", flush=True)
            update(args.token_file, code, names, entries_by_set)
        print(f"== work files in {WORK}", flush=True)
    left = [line for code in codes for line in check(code)]
    print("\n".join(left) if left else "no replaced word left", flush=True)
    if left:
        sys.exit(1)


if __name__ == "__main__":
    main()
