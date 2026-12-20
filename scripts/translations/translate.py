"""Translate the app's strings into its languages, with the glossary of each language.

Usage: python3 -I scripts/translations/translate.py --token-file FILE (--missing | --names a,b | --all-strings) CODE...
  --missing      translates the strings a language file lacks (new strings)
  --names a,b    translates these strings again in every language given (changed strings)
  --all-strings  translates every string (a new language)
  CODE           a language code of LANGUAGES, or all
Each answer is checked (names, plural forms, placeholders, plain text, length of short labels) and asked again with its
problems, up to MAX_TRIES times, then written to app/src/{main,gms}/res/<folder>/strings.xml in the English order.
"""
import argparse
import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from translations import (  # noqa: E402
    HERE, LANGUAGES, MAX_TRIES, REPO, SOURCE_SETS, WORK, answer_problems, answer_schema, english, existing,
    names_argument, normalized, plural_forms, read_glossary, render, run_claude, strings_file,
)

CHUNK_SIZE = 110
# A short label (English up to LABEL_MAX characters) may grow to LABEL_GROWTH times its length plus LABEL_SLACK, and
# any label may take LABEL_FLOOR characters: a word of 3 to 5 letters rarely has a shorter translation
LABEL_MAX = 40
LABEL_GROWTH = 1.5
LABEL_SLACK = 3
LABEL_FLOOR = 12
# Strings that sit in fixed space on screen: by the note of their context, or by their name
FIXED_CONTEXT = re.compile(r"\b(Button|button|Tab label|Filter chip|[Ss]witch|Status of|status of|Header|heading|"
                           r"Title|title|Option|option|Choice)\b")
FIXED_NAME = re.compile(
    r"^(mcp_tool_|mcp_tools_category_|tab_|server_status_|channel_status_|remote_access_status_|server_logs_type_|"
    r"wifi_monitor_notify_|calls_monitor_notify_|notification_filter_mode_)"
    r"|_(title|label|button|confirm|cancel|dismiss|ok|action|add|save|retry|browse|grant|restart|test|switch)$"
)
WRAPPING_CONTEXT = re.compile(r"Spoken by screen readers|spoken by screen readers|Error under|error|Message at the "
                              r"bottom|Text of the|text of the|notification shown|kind of file|description")


def fixed_space(entry):
    """Whether a string sits in fixed space on screen, where a longer translation breaks the layout."""
    note = entry["context"].split(";")[-1]
    if WRAPPING_CONTEXT.search(note):
        return False
    return bool(FIXED_CONTEXT.search(note) or FIXED_NAME.search(entry["name"]))


def length_problems(chunk, answer):
    """The short labels whose translation is too long: asked again, but accepted on the last try."""
    found = []
    for entry in chunk:
        value = answer.get(entry["name"])
        if not fixed_space(entry):
            continue
        if "english_forms" in entry and isinstance(value, dict):
            pairs = [(f"{entry['name']}[{q}]", entry["english_forms"].get(q, entry["english_forms"]["other"]), t)
                     for q, t in value.items()]
        elif isinstance(value, str):
            pairs = [(entry["name"], entry["english"], value)]
        else:
            continue
        for where, english_text, text in pairs:
            limit = max(len(english_text) * LABEL_GROWTH + LABEL_SLACK, LABEL_FLOOR)
            if len(english_text) <= LABEL_MAX and len(text.strip()) > limit:
                found.append(f"{where} is too long for its space on screen ({len(text.strip())} characters for "
                             f"{len(english_text)} in English): make it at most {int(limit)} characters and keep "
                             f"the same kind of wording, so an action name keeps its verb")
    return found


def system_prompt(code):
    """The rules of the translation into [code], with its glossary."""
    _, language, variant, plurals, extra = LANGUAGES[code]
    text = (HERE / "system_prompt.txt").read_text(encoding="utf-8")
    text = text.replace("{LANGUAGE}", language).replace("{VARIANT}", variant).replace("{PLURALS}", plurals)
    text = text.replace("{EXTRA}", extra)
    text += ("\nGLOSSARY: translate these terms of the app this way in every string, adapting only their grammatical "
             "form (plural, case, article) to the sentence:\n")
    text += "\n".join(f"- {row['source']}: {row['target']}" for row in read_glossary(code)) + "\n"
    return text


def message(code, chunk, found=None):
    _, language, variant, _, _ = LANGUAGES[code]
    keyed = {e["name"]: {k: v for k, v in e.items() if k != "name"} for e in chunk}
    text = (f"Translate these {len(chunk)} strings of the Android app into {language} as used in {variant}. "
            f"Answer with a JSON object with exactly the same names.\n\n"
            + json.dumps(keyed, ensure_ascii=False, indent=1))
    if found:
        text += "\n\nYour previous answer to this list had these problems. Answer again with every entry, fixed:\n"
        text += "\n".join(f"- {p}" for p in found)
    return text


def translate(token_file, code, mode, names, entries_by_set):
    prompt = system_prompt(code)
    plurals = plural_forms(code)
    for source_set in SOURCE_SETS:
        entries = entries_by_set[source_set]
        target = strings_file(code, source_set)
        translations = {} if mode == "all" else existing(target)
        if mode == "missing":
            todo = [e for e in entries if e["name"] not in translations]
        elif mode == "names":
            todo = [e for e in entries if e["name"] in names]
        else:
            todo = entries
        print(f"  {code} {source_set}: {len(todo)} to translate", flush=True)
        for start in range(0, len(todo), CHUNK_SIZE):
            chunk = todo[start:start + CHUNK_SIZE]
            label = f"{code}-{source_set}{start // CHUNK_SIZE + 1}"
            found = None
            for attempt in range(1, MAX_TRIES + 1):
                answer = normalized(run_claude(token_file, prompt, answer_schema(chunk, plurals),
                                               message(code, chunk, found), f"{label}-try{attempt}"))
                hard = answer_problems(chunk, answer, plurals)
                long = length_problems(chunk, answer) if not hard else []
                found = hard + long
                print(f"  {label} try {attempt}: {len(hard)} problems, {len(long)} too long", flush=True)
                if not hard and (not long or attempt == MAX_TRIES):
                    translations.update(answer)
                    break
                for problem in found[:10]:
                    print(f"    - {problem}", flush=True)
            else:
                raise SystemExit(f"{label}: still wrong after {MAX_TRIES} tries")
        if todo:
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(render(entries, translations, plurals), encoding="utf-8")
            ET.parse(target)
            print(f"  {code} {source_set}: wrote {target.relative_to(REPO)}", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--token-file", required=True)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--missing", action="store_true")
    mode.add_argument("--names")
    mode.add_argument("--all-strings", action="store_true")
    parser.add_argument("codes", nargs="+")
    args = parser.parse_args()
    codes = list(LANGUAGES) if args.codes == ["all"] else args.codes
    unknown = [code for code in codes if code not in LANGUAGES]
    if unknown:
        raise SystemExit(f"unknown language codes: {', '.join(unknown)} (regional languages: regional.py)")
    entries_by_set = {source_set: english(source_set) for source_set in SOURCE_SETS}
    names = names_argument(args.names, entries_by_set) if args.names else set()
    chosen = "missing" if args.missing else "names" if args.names else "all"
    failed = []
    for code in codes:
        print(f"== {code}", flush=True)
        try:
            translate(args.token_file, code, chosen, names, entries_by_set)
        except (SystemExit, RuntimeError, ValueError, KeyError, subprocess.TimeoutExpired) as error:
            print(f"!! {code} failed: {error}", flush=True)
            failed.append(code)
    print(f"== done; work files in {WORK}; failed: {', '.join(failed) or 'none'}", flush=True)
    if failed:
        sys.exit(1)


if __name__ == "__main__":
    main()
