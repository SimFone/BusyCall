#!/usr/bin/env python3
"""Builds spam-us.bin, the numbers BusyCall blocks as "Reported as spam".

    build.py reports.csv YYYY-MM-DD spam-us.bin
    build.py --self-test

reports.csv holds one reported number per line, repeats included (after a header), and the date is
the last day of reports in it. Only numbers reported more than once are kept: nobody checks the
reports, and one may be a mistake. blocking/SpamList.kt describes the format and reads it.
"""
import collections
import datetime
import re
import struct
import sys

MIN_REPORTS = 2
# A list outside these means the source is broken: keep the last good one instead.
MIN_COUNT, MAX_COUNT = 5_000, 400_000
# A North American number: neither its area code nor its exchange starts with 0 or 1, or ends in 11.
NUMBER = re.compile(r"1?((?!.11)[2-9]\d\d(?!.11)[2-9]\d{6})")


def numbers(lines):
    reports = collections.Counter()
    for line in lines:
        match = NUMBER.fullmatch(re.sub(r"[^0-9]", "", line))
        if match:
            reports[int(match.group(1))] += 1
    return sorted(n for n, times in reports.items() if times >= MIN_REPORTS)


def encode(found, day):
    header = b"BCSPAM1\n" + struct.pack(">ii", (day - datetime.date(1970, 1, 1)).days, len(found))
    return header + b"".join(n.to_bytes(5, "big") for n in found)


def self_test():
    lines = ["pattern", "2015591409", "12015591409", "(288) 549-6404", "2885496404", "7185550123",
             "0000000000", "0000000000", "9115550000", "9115550000", "2019115555", "2019115555", "", ""]
    day = datetime.date(1970, 1, 1) + datetime.timedelta(days=20000)
    data = encode(numbers(lines), day)
    print(data.hex())
    # The same bytes are in SpamListTest.kt.
    assert data.hex() == "42435350414d310a00004e2000000002" + "0078237bf1" + "00abfd2e54"


def main():
    if sys.argv[1:] == ["--self-test"]:
        return self_test()
    source, day, target = sys.argv[1:]
    with open(source, encoding="utf-8") as f:
        found = numbers(f)
    if not MIN_COUNT <= len(found) <= MAX_COUNT:
        sys.exit(f"{len(found)} numbers: the source looks broken")
    day = datetime.date.fromisoformat(day)
    if day > datetime.date.today():
        sys.exit(f"{day} is in the future")
    with open(target, "wb") as f:
        f.write(encode(found, day))
    print(f"{len(found)} numbers, reports up to {day}")


if __name__ == "__main__":
    main()
