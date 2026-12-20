"""The shared code of the app's translation scripts: the languages, the English source, the glossaries, the string
files, the checks of an answer and the call to the model.

The scripts send the strings to the `claude` CLI (`claude -p --bare`, Sonnet, no tools, JSON in and out) with the
token file given to them, read by an apiKeyHelper so the token never appears on a command line. How and when to run
them: docs/agents/PROJECT.md, "Translations (UI)".
"""
import csv
import json
import os
import re
import subprocess
import xml.etree.ElementTree as ET
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
GLOSSARY_DIR = REPO / "translations" / "glossary"
WORK = REPO / "build" / "translations"
SOURCE_SETS = ("main", "gms")
MAX_TRIES = 3
ROMANCE = "one, many, other"

# code: (folder, language, where it is used, plural forms, extra style rule)
LANGUAGES = {
    "it": ("values-it", "Italian", "Italy", ROMANCE, "Write Italian as used in Italy."),
    "fr": ("values-fr", "French", "France", ROMANCE,
           "Write French as used in France, with French typography: a space before : ; ? ! and inside « »."),
    "de": ("values-de", "German", "Germany", "one, other", "Write German as used in Germany, with short labels."),
    "es": ("values-es", "Spanish", "Spain", ROMANCE, "Write Spanish as used in Spain (for example móvil, ajustes)."),
    "es-419": ("values-b+es+419", "Spanish", "Latin America", ROMANCE,
               "Write Latin American Spanish, neutral across Latin America (for example teléfono, configuración, "
               "computadora); never Spain-only words or forms such as ordenador or vosotros."),
    "pt": ("values-pt", "Portuguese", "Portugal", ROMANCE,
           "Write European Portuguese as used in Portugal (for example telemóvel, ecrã, definições, ficheiro); "
           "never Brazilian words or forms."),
    "pt-BR": ("values-pt-rBR", "Portuguese", "Brazil", ROMANCE,
              "Write Brazilian Portuguese (for example celular, tela, configurações, arquivo, você)."),
    "zh-CN": ("values-zh-rCN", "Simplified Chinese", "mainland China and Singapore", "other",
              "Write Simplified Chinese as used in mainland China (for example 设置, 通知, 权限), with full-width "
              "punctuation (，。：？！) in Chinese text."),
    "zh-TW": ("values-zh-rTW", "Traditional Chinese", "Taiwan", "other",
              "Write Traditional Chinese as used in Taiwan, with Taiwan vocabulary (for example 設定, 通知, 權限, "
              "檔案, 網路) and full-width punctuation (，。：？！) in Chinese text."),
    "ko": ("values-ko", "Korean", "South Korea", "other",
           "Write Korean in the polite style of Google's Korean Android apps."),
    "ru": ("values-ru", "Russian", "Russia", "one, few, many, other", "Write Russian."),
    "ja": ("values-ja", "Japanese", "Japan", "other",
           "Write Japanese in the polite style of Google's Japanese Android apps for sentences, with short plain "
           "labels for buttons and headings, and full-width punctuation (、。) in Japanese text."),
    "hi": ("values-hi", "Hindi", "India", "one, other", "Write Hindi in Devanagari script."),
    "ta": ("values-ta", "Tamil", "India and Singapore", "one, other", "Write Tamil in Tamil script."),
    "ms": ("values-ms", "Malay", "Malaysia and Singapore", "other", "Write Malay (Bahasa Melayu)."),
    "bn": ("values-bn", "Bengali", "India and Bangladesh", "one, other", "Write Bengali in Bengali script."),
    "mr": ("values-mr", "Marathi", "India", "one, other", "Write Marathi in Devanagari script."),
    "te": ("values-te", "Telugu", "India", "one, other", "Write Telugu in Telugu script."),
}

# code: (folder, parent code, region): a regional language holds only the strings whose words differ from its parent's
REGIONS = {
    "fr-CA": ("values-fr-rCA", "fr", "Canada (Quebec)"),
    "zh-HK": ("values-zh-rHK", "zh-TW", "Hong Kong"),
}

ELEMENT = re.compile(r'^\s*<(string|plurals) name="([^"]+)"')
COMMENT = re.compile(r"^\s*<!--\s*(.*?)\s*-->\s*$")
SPECIFIER = re.compile(r"%(?:%|\d+\$[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]|[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]|.?)")
INSTEAD_OF = re.compile(r"^instead of (.+?)(?:;|$)")


def plural_forms(code):
    """The plural forms of a language or of a regional language, in the order Android files write them."""
    if code in REGIONS:
        code = REGIONS[code][1]
    return [form.strip() for form in LANGUAGES[code][3].split(",")]


def folder(code):
    return REGIONS[code][0] if code in REGIONS else LANGUAGES[code][0]


def strings_file(code, source_set):
    return REPO / f"app/src/{source_set}/res/{folder(code)}/strings.xml"


def unescape(raw):
    """A string resource as written, as Android shows it."""
    def one(match):
        escaped = match.group(1)
        if escaped == "n":
            return "\n"
        if escaped == "t":
            return "\t"
        if len(escaped) == 5:
            return chr(int(escaped[1:], 16))
        return escaped
    return re.sub(r"\\(u[0-9a-fA-F]{4}|.)", one, raw)


def android_escape(text):
    """Plain text as an Android string resource writes it."""
    text = text.strip().replace("\\", "\\\\")
    text = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    text = text.replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n").replace("\t", "\\t")
    return "\\" + text if text.startswith(("@", "?")) else text


def source_entries(xml_text):
    """The translatable strings of an English strings.xml, in order, each with its context: the section comment (a
    comment after a blank line), then its own note (the comments right above it). A string marked
    translatable="false" is left out with its note."""
    lines = xml_text.split("\n")
    result, section, notes, prev_blank, i = [], "", [], True, 0
    while i < len(lines):
        line = lines[i]
        comment = COMMENT.match(line)
        element = ELEMENT.match(line)
        if comment:
            if prev_blank:
                section, notes = comment.group(1), []
            else:
                notes.append(comment.group(1))
            prev_blank = False
        elif element:
            block = [line]
            if element.group(1) == "plurals":
                while "</plurals>" not in lines[i]:
                    i += 1
                    block.append(lines[i])
            node = ET.fromstring("\n".join(block))
            if node.get("translatable") != "false":
                entry = {"name": node.get("name"), "context": "; ".join(c for c in [section] + notes if c)}
                if node.tag == "plurals":
                    entry["english_forms"] = {item.get("quantity"): unescape("".join(item.itertext()))
                                              for item in node}
                else:
                    entry["english"] = unescape("".join(node.itertext()))
                result.append(entry)
            notes, prev_blank = [], False
        else:
            prev_blank = line.strip() == ""
        i += 1
    return result


def english(source_set):
    return source_entries((REPO / f"app/src/{source_set}/res/values/strings.xml").read_text(encoding="utf-8"))


def existing(path):
    """The strings of a translation file as plain text: name to text, or to its forms for a plural."""
    if not path.exists():
        return {}
    found = {}
    for element in ET.parse(path).getroot():
        if element.tag == "string":
            found[element.get("name")] = unescape("".join(element.itertext()))
        elif element.tag == "plurals":
            found[element.get("name")] = {item.get("quantity"): unescape("".join(item.itertext())) for item in element}
    return found


def render(entries, translations, plurals):
    """The strings of [translations] that [entries] names, in the order of the English, the plural forms in the order
    of the language."""
    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
    for entry in entries:
        if entry["name"] not in translations:
            continue
        value = translations[entry["name"]]
        if "english_forms" in entry:
            lines.append(f'    <plurals name="{entry["name"]}">')
            for quantity in plurals:
                lines.append(f'        <item quantity="{quantity}">{android_escape(value[quantity])}</item>')
            lines.append("    </plurals>")
        else:
            lines.append(f'    <string name="{entry["name"]}">{android_escape(value)}</string>')
    lines.append("</resources>")
    return "\n".join(lines) + "\n"


def read_glossary(code):
    """The rows of a glossary file: dicts with source (the English term), target (its translation) and
    developer_comments (what it means, or, in a regional glossary, "instead of" the parent's words)."""
    path = GLOSSARY_DIR / f"{code}.csv"
    with path.open(encoding="utf-8", newline="") as file:
        return list(csv.DictReader(file))


def replaced_words(rows):
    """The parent's words a regional glossary replaces: each "instead of a/b" comment gives a and b."""
    words = []
    for row in rows:
        match = INSTEAD_OF.match(row["developer_comments"])
        if match:
            words.extend(word.strip() for word in match.group(1).split("/") if word.strip())
    return words


def words_left(parent, overrides, words):
    """The strings a regional language shows (its override, else the parent's) that still hold one of [words],
    compared without case, as (name, word) pairs."""
    found = []
    for name, value in parent.items():
        shown = overrides.get(name, value)
        texts = shown.values() if isinstance(shown, dict) else [shown]
        for word in words:
            if any(word.lower() in text.lower() for text in texts):
                found.append((name, word))
    return found


def normalized(answer):
    """The answer with the quote escapes a model sometimes adds (\\" and \\') written as the plain quotes they mean."""
    def plain(text):
        return text.replace('\\"', '"').replace("\\'", "'") if isinstance(text, str) else text
    return {name: ({q: plain(t) for q, t in value.items()} if isinstance(value, dict) else plain(value))
            for name, value in answer.items()}


def answer_problems(chunk, answer, plurals, required=True):
    """What is wrong in [answer] for the strings of [chunk]: names, plural forms, placeholders, plain text."""
    found = []
    by_name = {entry["name"]: entry for entry in chunk}
    extra = [name for name in answer if name not in by_name]
    missing = [name for name in by_name if name not in answer] if required else []
    if missing or extra:
        found.append(f"the names must be exactly those you received; missing {missing}, extra {extra}")
    for name, value in answer.items():
        entry = by_name.get(name)
        if entry is None:
            continue
        if "english_forms" in entry:
            if not isinstance(value, dict) or sorted(value) != sorted(plurals):
                found.append(f"{name} must be an object with exactly the forms {', '.join(plurals)}")
                continue
            texts = {f"{name}[{q}]": t for q, t in value.items()}
            expected = Counter(SPECIFIER.findall(entry["english_forms"]["other"]))
        else:
            if not isinstance(value, str):
                found.append(f"{name} must be a string")
                continue
            texts = {name: value}
            expected = Counter(SPECIFIER.findall(entry["english"]))
        for where, text in texts.items():
            if Counter(SPECIFIER.findall(text)) != expected:
                found.append(f"{where} must keep exactly the placeholders {sorted(expected.elements())}")
            if "\\" in text:
                found.append(f"{where} must be plain text, without backslashes")
            if not text.strip():
                found.append(f"{where} is empty")
    return found


def answer_schema(chunk, plurals, required=True):
    """The JSON schema of an answer for [chunk]: a string per string, the language's forms per plural."""
    forms = {"type": "object", "properties": {q: {"type": "string"} for q in plurals}, "required": plurals,
             "additionalProperties": False}
    properties = {e["name"]: (forms if "english_forms" in e else {"type": "string"}) for e in chunk}
    schema = {"type": "object", "properties": properties, "additionalProperties": False}
    if required:
        schema["required"] = list(properties)
    return schema


def run_claude(token_file, system_prompt, schema, text, label):
    """The structured answer of the model to [text]; the prompt and the answer are kept in WORK under [label]."""
    WORK.mkdir(parents=True, exist_ok=True)
    prompt_file = WORK / f"{label}-system.txt"
    prompt_file.write_text(system_prompt, encoding="utf-8")
    (WORK / f"{label}-message.txt").write_text(text, encoding="utf-8")
    out_file = WORK / f"{label}-answer.json"
    env = {k: v for k, v in os.environ.items() if k != "ANTHROPIC_API_KEY"}
    settings = json.dumps({"apiKeyHelper": f"cat {Path(token_file).resolve()}"})
    command = ["claude", "-p", "--bare", "--settings", settings, "--model", "sonnet",
               "--system-prompt-file", str(prompt_file), "--tools", "", "--strict-mcp-config",
               "--disable-slash-commands", "--no-session-persistence", "--output-format", "json",
               "--json-schema", json.dumps(schema)]
    with open(out_file, "w", encoding="utf-8") as out:
        subprocess.run(command, input=text, stdout=out, stderr=subprocess.DEVNULL, text=True, cwd=WORK,
                       timeout=1800, env=env, check=False)
    result = json.loads(out_file.read_text(encoding="utf-8"))
    if result.get("is_error"):
        raise RuntimeError(f"the model call failed: {str(result)[:500]}")
    structured = result.get("structured_output")
    return structured if structured is not None else json.loads(result["result"])


def names_argument(value, entries_by_set):
    """The names given to --names, checked against the English strings of every source set."""
    names = [name.strip() for name in value.split(",") if name.strip()]
    known = {entry["name"] for entries in entries_by_set.values() for entry in entries}
    unknown = [name for name in names if name not in known]
    if unknown:
        raise SystemExit(f"not translatable English strings: {', '.join(unknown)}")
    return set(names)
