"""Tests of the translation scripts' own logic (no model is called).

Run with: python3 -m unittest discover -s scripts/translations
"""
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
import translations  # noqa: E402
from regional import merged  # noqa: E402
from translate import fixed_space, length_problems  # noqa: E402

SOURCE = """<resources>
    <!-- App name: not translated -->
    <string name="app_name" translatable="false">Android Remote Control MCP</string>

    <!-- Settings tab: the pages -->
    <string name="settings_title">Settings</string>
    <!-- Button that starts the server -->
    <string name="start">Start</string>
    <!-- %1$d is a number of apps -->
    <plurals name="apps">
        <item quantity="one">%1$d app</item>
        <item quantity="other">%1$d apps</item>
    </plurals>
</resources>
"""


class SourceEntriesTest(unittest.TestCase):
    def test_keeps_translatable_strings_in_order_with_their_section_and_note(self):
        entries = translations.source_entries(SOURCE)

        self.assertEqual(["settings_title", "start", "apps"], [e["name"] for e in entries])
        self.assertEqual("Settings tab: the pages", entries[0]["context"])
        self.assertEqual("Settings tab: the pages; Button that starts the server", entries[1]["context"])
        self.assertEqual({"one": "%1$d app", "other": "%1$d apps"}, entries[2]["english_forms"])


class EscapingTest(unittest.TestCase):
    def test_android_escape_and_unescape_are_inverse(self):
        for text in ["L'app dit \"oui\"", "a\nb", "50 % & <tag>", "@home", "back\\slash"]:
            escaped = translations.android_escape(text)
            node = ET.fromstring(f"<string>{escaped}</string>")
            self.assertEqual(text, translations.unescape("".join(node.itertext())), text)


class RenderTest(unittest.TestCase):
    def test_writes_the_english_order_and_the_language_plural_forms_and_skips_absent_names(self):
        entries = translations.source_entries(SOURCE)
        text = translations.render(entries, {"apps": {"one": "%1$d app", "many": "%1$d di app", "other": "%1$d app"},
                                             "settings_title": "Impostazioni"}, ["one", "many", "other"])

        self.assertLess(text.index("settings_title"), text.index('name="apps"'))
        self.assertNotIn('name="start"', text)
        self.assertEqual(["one", "many", "other"],
                         [item.get("quantity") for item in ET.fromstring(text).find("plurals")])


class GlossaryTest(unittest.TestCase):
    def test_reads_quoted_fields_and_the_words_a_regional_glossary_replaces(self):
        with tempfile.TemporaryDirectory() as folder:
            Path(folder, "xx.csv").write_text(
                'source,target,developer_comments\n'
                'tap (verb),toucher,"instead of appuyer/appuyez; ""Touchez X"", without ""sur"""\n'
                'email,courriel,instead of e-mail\n'
                'Event Channel,Canal,"a service, with a comma"\n', encoding="utf-8")
            with mock.patch.object(translations, "GLOSSARY_DIR", Path(folder)):
                rows = translations.read_glossary("xx")

        self.assertEqual("a service, with a comma", rows[2]["developer_comments"])
        self.assertEqual(["appuyer", "appuyez", "e-mail"], translations.replaced_words(rows))

    def test_every_language_and_region_has_a_glossary_with_the_same_columns(self):
        for code in list(translations.LANGUAGES) + list(translations.REGIONS):
            rows = translations.read_glossary(code)
            self.assertTrue(rows, code)
            self.assertEqual(["source", "target", "developer_comments"], list(rows[0]), code)

    def test_every_language_glossary_translates_the_same_terms(self):
        terms = [row["source"] for row in translations.read_glossary("it")]
        for code in translations.LANGUAGES:
            self.assertEqual(terms, [row["source"] for row in translations.read_glossary(code)], code)


class WordsLeftTest(unittest.TestCase):
    def test_finds_a_replaced_word_in_a_parent_string_or_an_override_ignoring_case(self):
        parent = {"a": "Appuyez pour ouvrir", "b": "Ouvrir", "c": {"one": "%1$d e-mail", "other": "%1$d e-mails"}}

        self.assertEqual([("a", "appuyez"), ("c", "e-mail")],
                         translations.words_left(parent, {}, ["appuyez", "e-mail"]))
        self.assertEqual([], translations.words_left(
            parent, {"a": "Touchez pour ouvrir", "c": {"one": "%1$d courriel", "other": "%1$d courriels"}},
            ["appuyez", "e-mail"]))


class AnswerProblemsTest(unittest.TestCase):
    def test_flags_lost_placeholders_backslashes_wrong_forms_and_unknown_names(self):
        chunk = translations.source_entries(SOURCE)
        answer = {"settings_title": "Impo\\'stazioni", "start": "Avvia",
                  "apps": {"one": "%1$d app", "other": "app"}, "ghost": "x"}

        problems = translations.answer_problems(chunk, answer, ["one", "many", "other"])

        self.assertTrue(any("ghost" in p for p in problems))
        self.assertTrue(any("settings_title must be plain text" in p for p in problems))
        self.assertTrue(any("apps must be an object with exactly the forms" in p for p in problems))

    def test_a_regional_answer_may_leave_names_out(self):
        chunk = translations.source_entries(SOURCE)

        self.assertEqual([], translations.answer_problems(chunk, {"start": "Démarrer"}, ["one", "other"],
                                                          required=False))
        self.assertNotIn("required", translations.answer_schema(chunk, ["one", "other"], required=False))


class RegionalMergeTest(unittest.TestCase):
    def test_a_new_answer_overrides_and_a_parent_answer_or_no_answer_drops_the_override(self):
        parent = {"a": "Appuyez", "b": "Ouvrir", "c": "Fermer", "d": "Garder"}
        overrides = {"a": "Touchez (old)", "b": "Ouvrir (old)", "d": "Garder (kept)"}

        result = merged(overrides, parent, ["a", "b", "c"], {"a": "Touchez", "c": "Fermer"})

        self.assertEqual({"a": "Touchez", "d": "Garder (kept)"}, result)


class LengthTest(unittest.TestCase):
    def test_only_a_short_label_in_fixed_space_may_be_too_long(self):
        button = {"name": "start", "context": "Server tab: button that starts the server", "english": "Start"}
        description = {"name": "start_description", "context": "Settings: description under the switch",
                       "english": "Start"}

        self.assertTrue(fixed_space(button))
        self.assertFalse(fixed_space(description))
        self.assertEqual(1, len(length_problems([button], {"start": "Avvia il server MCP adesso"})))
        self.assertEqual([], length_problems([button], {"start": "Avvia"}))

    def test_a_too_long_label_is_asked_again_with_its_limit_and_its_verb_kept(self):
        tool = {"name": "mcp_tool_wake_screen", "context": "Settings, MCP Tools: name of a tool, an action name",
                "english": "Wake Screen"}

        problems = length_problems([tool], {"mcp_tool_wake_screen": "Bildschirm aktivieren"})

        self.assertEqual(1, len(problems))
        self.assertIn("at most 19 characters", problems[0])
        self.assertIn("an action name keeps its verb", problems[0])


if __name__ == "__main__":
    unittest.main()
