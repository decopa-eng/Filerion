import tempfile
import unittest
from pathlib import Path
from junit_evidence import collect


class EvidenceTest(unittest.TestCase):
    def report(self, root, name, cases, tests=1, failures=0, errors=0, skipped=0):
        p = root / name
        p.write_text(f'<testsuite tests="{tests}" failures="{failures}" errors="{errors}" skipped="{skipped}">{cases}</testsuite>')
        return p

    def case(self, name, body=""):
        return f'<testcase classname="com.decopa.filerion.core.ExampleTest" name="{name}">{body}</testcase>'

    def test_sorted_and_redacted(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            z = self.report(root, 'z.xml', self.case('z', '<failure>private-path</failure>'), failures=1)
            a = self.report(root, 'a.xml', self.case('a', '<system-out>secret</system-out>'))
            totals, cases = collect([z, a])
            self.assertEqual(totals, dict(tests=2, failures=1, errors=0, skipped=0))
            self.assertEqual([c['method'] for c in cases], ['a', 'z'])
            self.assertEqual([c['status'] for c in cases], ['passed', 'failure'])
            self.assertNotIn('secret', str(cases))
            self.assertNotIn('private-path', str(cases))

    def test_duplicate_and_count_mismatch(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            a = self.report(root, 'a.xml', self.case('a'))
            b = self.report(root, 'b.xml', self.case('a'))
            with self.assertRaises(ValueError):
                collect([a, b])
            b = self.report(root, 'b.xml', self.case('b'), tests=2)
            with self.assertRaises(ValueError):
                collect([b])

    def test_bad_identity_and_ambiguous_outcome(self):
        with tempfile.TemporaryDirectory() as d:
            root = Path(d)
            a = self.report(root, 'a.xml', self.case('a secret'))
            with self.assertRaises(ValueError):
                collect([a])
            a = self.report(root, 'a.xml', self.case('a', '<failure/><error/>'), failures=1, errors=1)
            with self.assertRaises(ValueError):
                collect([a])


if __name__ == '__main__':
    unittest.main()
