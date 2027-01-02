#!/usr/bin/env python3
"""Check a finished APK or AAB for Widevine. See docs/widevine-builds.md.

    scripts/check-widevine.py --expect off app-release.aab   fails on any trace of it
    scripts/check-widevine.py --expect on  app-release.apk   fails if a layer lacks it

`--expect` also takes the true/false that scripts/widevine.js prints. Use release builds:
a debug APK has no JavaScript bundle.
"""
import argparse
import re
import sys
import zipfile

# Searched in every file of the archive, ignoring case, as UTF-8 and as UTF-16 (how Hermes
# stores a string that isn't plain ASCII).
TEXT_TRACES = [
    'widevine',                                          # names, texts, file names
    'edef8ba9-79d6-4ace-a3c8-27dcd51d21ed',              # the Widevine system id
    'drmlicense',                                        # Audible's licence exchange
    'android/media/MediaCrypto',                         # decrypting with the phone's DRM module
    # Its licence requests. Not plain MediaDrm: Android's compiler (R8) puts a helper in
    # every app that closes any kind of object, and one of them is MediaDrm.
    'android/media/MediaDrm$',
    'OMX.google.raw.decoder',                            # the codec that returns decrypted audio
]
BYTE_TRACES = {'the Widevine system id (bytes)': bytes.fromhex('edef8ba979d64acea3c827dcd51d21ed')}

# The layers a build with Widevine has it in, and the files of each.
LAYERS = {
    'JavaScript bundle': r'(^|/)assets/index\.android\.bundle$',
    'Kotlin (dex)': r'(^|/)classes\d*\.dex$',
    'Rust library': r'(^|/)librust_core\.so$',
}


def patterns():
    for text in TEXT_TRACES:
        for encoding in ('utf-8', 'utf-16-le'):
            yield text, re.compile(re.escape(text.encode(encoding)), re.IGNORECASE)
    for name, value in BYTE_TRACES.items():
        yield name, re.compile(re.escape(value))


def excerpt(data, match):
    around = data[max(0, match.start() - 30):match.end() + 30]
    return re.sub(rb'[^ -~]+', b' ', around).decode().strip()


def find_traces(archive):
    """{file: [(trace, excerpt)]} for every file, its name included."""
    found = {}
    for name in archive.namelist():
        data = name.encode() + b'\0' + archive.read(name)
        hits = [(trace, excerpt(data, match)) for trace, pattern in PATTERNS if (match := pattern.search(data))]
        if hits:
            found[name] = hits
    return found


def check(path, expect_on):
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        found = find_traces(archive)

    problems = []
    for layer, pattern in LAYERS.items():
        files = [name for name in names if re.search(pattern, name)]
        if not files:
            problems.append(f'no {layer} found: is this a release build?')
        elif expect_on:
            # Every library must have it, but only one of the dex files will.
            having = [name for name in files if 'widevine' in dict(found.get(name, []))]
            if not having or (layer == 'Rust library' and len(having) < len(files)):
                problems.append(f'{layer}: no Widevine in {", ".join(set(files) - set(having))}')
    if not expect_on:
        for name, hits in found.items():
            problems += [f'{name}: {trace} in "{text}"' for trace, text in hits]
    return problems


PATTERNS = list(patterns())

parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
parser.add_argument('--expect', required=True, choices=['on', 'off', 'true', 'false'])
parser.add_argument('files', nargs='+')
args = parser.parse_args()
on = args.expect in ('on', 'true')

failed = False
for file in args.files:
    problems = check(file, on)
    failed = failed or bool(problems)
    print(f'{"FAILED" if problems else "OK"}: {file} ({"with" if on else "without"} Widevine expected)')
    for problem in problems:
        print(f'  {problem}')
sys.exit(failed)
