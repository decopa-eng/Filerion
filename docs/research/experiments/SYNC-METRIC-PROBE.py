"""Research-only deletion gate and measurement arithmetic; no real mutations."""
import itertools
import json
import math


def deletion_allowed(facts, count, total, max_count=10, max_fraction=0.05):
    return (all(v is True for v in facts) and type(count) is int
            and type(total) is int and 0 < count <= total
            and count <= max_count and count / total <= max_fraction)


def percentile(values, p):
    if not values or not 0 < p <= 1 or any(not math.isfinite(v) or v < 0 for v in values):
        raise ValueError('invalid sample')
    return sorted(values)[math.ceil(p * len(values)) - 1]


def main():
    # complete scan, same scope, fresh plan, explicit opt-in,
    # verified retention, conditional mutation, current authorization.
    for facts in itertools.product((False, True), repeat=7):
        assert deletion_allowed(facts, 1, 100) == all(facts)
    for i in range(7):
        facts = [True] * 7
        facts[i] = None
        assert not deletion_allowed(facts, 1, 100)
    boundaries = [(0, 100, False), (1, 0, False), (1, 20, True),
                  (1, 19, False), (10, 200, True), (11, 1000, False),
                  (11, 10, False), (True, 100, False)]
    for count, total, expected in boundaries:
        assert deletion_allowed([True]*7, count, total) == expected
    samples = list(range(1, 101))
    assert percentile(samples, .5) == 50
    assert percentile(samples, .95) == 95
    assert percentile([100, 1], .95) == 100
    for invalid in ([], [float('nan')], [-1], [float('inf')]):
        try:
            percentile(invalid, .95)
        except ValueError:
            pass
        else:
            raise AssertionError('invalid sample accepted')
    print(json.dumps({'boolean_cases': 128, 'unknown_cases': 7,
                      'threshold_cases': len(boundaries), 'percentile_cases': 7}, sort_keys=True))


if __name__ == '__main__':
    main()
