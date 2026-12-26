"""Tests of `java_scan.py`'s own functions; the gates that use it test the rest through their fixtures."""
import unittest

from java_scan import arguments, expression_end


class ExpressionEndTest(unittest.TestCase):
    def cut(self, text: str) -> str:
        return text[:expression_end(text, 0)]

    def test_it_stops_at_a_top_level_semicolon_comma_or_closing_bracket(self):
        for text in ('A + "b";', 'A + "b", c', 'A + "b") x'):
            self.assertEqual('A + "b"', self.cut(text), text)

    def test_it_passes_brackets_literals_and_type_arguments(self):
        for text in ('f(a, b)', '"a;,)"', "c(';')", 'Map.<K, V>of()'):
            self.assertEqual(text, self.cut(text + ";"), text)

    def test_arguments_splits_at_top_level_commas_only(self):
        self.assertEqual(['a', 'f(b, c)', '"d,e"'], arguments('a, f(b, c), "d,e"'))


if __name__ == "__main__":
    unittest.main()
