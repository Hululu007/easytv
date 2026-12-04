#!/usr/bin/env python3
"""resource-parity-gate.py — see resource-parity-gate.sh for the contract.

纯静态分析：不调用 Gradle、不读取 build/ 产物、不联网。
判据与误报边界见 .sh 头部注释；本文件只实现，不改判据。
"""
import json
import os
import re
import shutil
import sys

ROOT = os.getcwd()
RES = os.path.join(ROOT, 'app', 'src', 'main', 'res')
ALLOWLIST = os.path.join(ROOT, 'scripts', 'arch', 'resource-parity-external.json')

# Values 目录里用 <tag name="..."> 声明的资源类型。
VALUES_TYPES = {
    'string', 'color', 'dimen', 'style', 'integer', 'bool', 'string-array',
    'integer-array', 'attr', 'fraction', 'plurals', 'item',
}
# 密度目录：只有密度限定符的 drawable/mipmap 是合法的 base（lint 也这么认）。
DENSITY = {'ldpi', 'mdpi', 'hdpi', 'xhdpi', 'xxhdpi', 'xxxhdpi', 'nodpi', 'anydpi', 'tvdpi'}
# 布局引用里要检查的类型。
CHECKED = ('style', 'drawable', 'color', 'string', 'dimen', 'layout', 'menu',
           'mipmap', 'raw', 'anim')
REF_RX = re.compile(r'@(%s)/([a-zA-Z0-9_.]+)' % '|'.join(CHECKED))
STYLE_DECL_RX = re.compile(
    r'<(string|color|dimen|style|integer|bool|string-array|integer-array|attr|fraction|plurals)\b'
    r'[^>]*?name="([^"]+)"')
FILE_SUFFIXES = ('.9.png', '.png', '.webp', '.jpg', '.jpeg', '.xml', '.ogg', '.mp3',
                 '.ttf', '.otf', '.json', '.wav', '.mp4')


def res_dirs():
    if not os.path.isdir(RES):
        return []
    return sorted(d for d in os.listdir(RES) if os.path.isdir(os.path.join(RES, d)))


def build_index():
    """type -> name -> set(dir). Only our own res/; AAR resources are unknowable here."""
    idx = {}
    for d in res_dirs():
        base_type = d.split('-')[0]
        dp = os.path.join(RES, d)
        for fn in os.listdir(dp):
            p = os.path.join(dp, fn)
            if not os.path.isfile(p):
                continue
            if base_type == 'values':
                if not fn.endswith('.xml'):
                    continue
                try:
                    txt = open(p, encoding='utf-8', errors='ignore').read()
                except OSError:
                    continue
                for m in STYLE_DECL_RX.finditer(txt):
                    idx.setdefault(m.group(1), {}).setdefault(m.group(2), set()).add(d)
            else:
                name = fn
                for suf in FILE_SUFFIXES:
                    if name.endswith(suf):
                        name = name[:-len(suf)]
                        break
                idx.setdefault(base_type, {}).setdefault(name, set()).add(d)
    return idx


def has_base(rtype, ds):
    """True if Android would resolve this reference WITHOUT the qualifier being present."""
    if rtype == 'color':
        # @color/X may come from values/colors.xml (<color name>) or res/color/X.xml.
        return 'values' in ds or 'color' in ds
    if rtype in ('drawable', 'mipmap'):
        for d in ds:
            if d == rtype:
                return True
            if any(q in DENSITY for q in d.split('-')[1:]):
                return True
        return False
    if rtype in VALUES_TYPES:
        return 'values' in ds
    return rtype in ds


def collect_refs():
    """(type, name, relative_path, line) for every reference inside res/layout*."""
    out = []
    for d in res_dirs():
        if not d.startswith('layout'):
            continue
        dp = os.path.join(RES, d)
        for fn in sorted(os.listdir(dp)):
            if not fn.endswith('.xml'):
                continue
            p = os.path.join(dp, fn)
            try:
                lines = open(p, encoding='utf-8', errors='ignore').read().splitlines()
            except OSError:
                continue
            for i, line in enumerate(lines, 1):
                for m in REF_RX.finditer(line):
                    out.append((m.group(1), m.group(2), '%s/%s' % (d, fn), i))
    return out


def load_allowlist():
    if not os.path.isfile(ALLOWLIST):
        return None
    try:
        data = json.load(open(ALLOWLIST, encoding='utf-8'))
    except (OSError, ValueError) as exc:
        raise SystemExit('ERROR: cannot read %s: %s' % (ALLOWLIST, exc))
    allowed = set()
    for entry in data.get('external_resources', []):
        ref = entry.get('ref')
        if ref and '/' in ref:
            allowed.add(ref)
    return allowed


def scan(idx, refs, allowlist):
    """Return (violations, external, unregistered).

    violations   : our res has the name, but only under qualifier dirs -> crash on phone
    external     : name not in our res, registered in the allowlist -> AAR-provided
    unregistered : name not in our res and NOT allowlisted. This is the typo net:
                   `@style/Contorl` lands here instead of being silently treated as
                   "AAR-provided". A genuinely new dependency resource lands here too,
                   which is the point: adding one becomes a reviewable act.
    """
    violations, external, unregistered = [], [], []
    for rtype, name, where, line in refs:
        ds = idx.get(rtype, {}).get(name)
        if not ds:
            key = '%s/%s' % (rtype, name)
            (external if key in allowlist else unregistered).append((rtype, name, where, line))
        elif not has_base(rtype, ds):
            violations.append((rtype, name, where, line, sorted(ds)))
    return violations, external, unregistered


def report(violations, external, unregistered, total, verbose):
    problems = 0
    if verbose:
        for rtype, name in sorted({(r, n) for r, n, _, _ in external}):
            print('  note  %s/%s — 依赖 AAR 提供（已登记），不判' % (rtype, name))
        print()

    if unregistered:
        grouped = {}
        for rtype, name, where, line in unregistered:
            grouped.setdefault('%s/%s' % (rtype, name), []).append((where, line))
        print('RESOURCE PARITY GATE FAILED: %d 个引用的资源既不在 res/ 里，'
              '也没登记为依赖资源' % len(grouped), file=sys.stderr)
        print('（要么是拼写错误 —— 那会在运行期 inflate 时解析失败；'
              '要么是新依赖的资源 —— 请登记到 %s）'
              % os.path.relpath(ALLOWLIST, ROOT).replace(os.sep, '/'), file=sys.stderr)
        print('', file=sys.stderr)
        for key, hits in sorted(grouped.items()):
            print('  @%s' % key, file=sys.stderr)
            for where, line in hits[:6]:
                print('        %s:%d' % (where, line), file=sys.stderr)
            if len(hits) > 6:
                print('        … 另有 %d 处' % (len(hits) - 6), file=sys.stderr)
        print('', file=sys.stderr)
        problems += len(grouped)

    if violations:
        # Group by resource so one missing style that 100 layouts use is one finding.
        grouped = {}
        for rtype, name, where, line, ds in violations:
            grouped.setdefault('%s/%s' % (rtype, name), (tuple(ds), []) )[1].append((where, line))
        print('RESOURCE PARITY GATE FAILED: %d 个资源只定义在 qualifier 目录里'
              % len(grouped), file=sys.stderr)
        print('（res/layout* 同时被电视和手机消费；手机走默认配置时这些引用解析不到）',
              file=sys.stderr)
        print('', file=sys.stderr)
        for key, (ds, hits) in sorted(grouped.items()):
            print('  @%s' % key, file=sys.stderr)
            print('      只在: %s' % ', '.join(ds), file=sys.stderr)
            print('      引用 (%d 处):' % len(hits), file=sys.stderr)
            for where, line in hits[:10]:
                print('        %s:%d' % (where, line), file=sys.stderr)
            if len(hits) > 10:
                print('        … 另有 %d 处' % (len(hits) - 10), file=sys.stderr)
            print('', file=sys.stderr)
        print('修法：在 res/values/ 或对应的无 qualifier 目录里补一份 base 定义'
              '（qualifier 目录那份保留并继续覆盖）。', file=sys.stderr)
        problems += len(grouped)

    if problems:
        return 1
    print('RESOURCE PARITY GATE OK: 布局资源引用全部有 base 定义'
          '（%d 条引用；另有 %d 个资源已登记为依赖 AAR 提供，未判）'
          % (total, len({(r, n) for r, n, _, _ in external})))
    return 0


# --------------------------------------------------------------------- self-test
def _run_gate():
    idx = build_index()
    refs = collect_refs()
    allow = load_allowlist()
    if allow is None:
        raise SystemExit('ERROR: missing allowlist: %s' % ALLOWLIST)
    violations, external, unregistered = scan(idx, refs, allow)
    return violations, external, unregistered, len(refs)


def _expect_red(label, expect_substrings):
    violations, external, unregistered, total = _run_gate()
    if not violations:
        print('SELF-TEST FAILED: guard stayed green when %s' % label, file=sys.stderr)
        return False
    blob = '\n'.join('%s %s %s:%d %s' % v for v in violations)
    for sub in expect_substrings:
        if sub not in blob:
            print('SELF-TEST FAILED: %s did not report %r; got:\n%s'
                  % (label, sub, blob[:800]), file=sys.stderr)
            return False
    return True


def run_self_test():
    print('== self-test 1/3: baseline must be green ==')
    violations, external, unregistered, total = _run_gate()
    if violations or unregistered:
        print('SELF-TEST FAILED: current tree already violates the rule:', file=sys.stderr)
        report(violations, external, unregistered, total, False)
        print('  -> 这是新发现的同类缺陷，先修 base 定义再继续（不要改判据迁就）。',
              file=sys.stderr)
        return 1
    print('   OK    baseline green (%d refs; %d registered as AAR-provided)'
          % (total, len({(r, n) for r, n, _, _ in external})))
    print()

    # ---------------------------------------------------------------- probe A
    print('== self-test 2/3: typo probe must go red ==')
    probe = os.path.join(RES, 'layout', '__parity_probe__.xml')
    body = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"\n'
        '    android:layout_width="match_parent"\n'
        '    android:layout_height="match_parent">\n'
        '    <View\n'
        '        style="@style/__Nonexistent__"\n'
        '        android:layout_width="1dp"\n'
        '        android:layout_height="1dp" />\n'
        '</LinearLayout>\n'
    )
    try:
        with open(probe, 'w', encoding='utf-8', newline='\n') as h:
            h.write(body)
        violations, external, unregistered, total = _run_gate()
        hit = [u for u in unregistered if u[1] == '__Nonexistent__']
        if not hit:
            print('SELF-TEST FAILED: @style/__Nonexistent__ was NOT reported as '
                  'unregistered external resource (the typo net is broken)',
                  file=sys.stderr)
            return 1
        rc = report(violations, external, unregistered, total, False)
        if rc != 1:
            print('SELF-TEST FAILED: gate returned %d for the typo probe' % rc,
                  file=sys.stderr)
            return 1
        print('   OK    typo probe failed the gate and named layout/__parity_probe__.xml')
    finally:
        if os.path.exists(probe):
            os.remove(probe)
    print()

    # ---------------------------------------------------------------- probe B
    print('== self-test 3/3: hiding a base style must go red ==')
    styles = os.path.join(RES, 'values', 'styles.xml')
    backup = styles + '.parity-backup'
    shutil.copy2(styles, backup)
    try:
        txt = open(styles, encoding='utf-8').read()
        target = re.search(r'<style name="Control">.*?</style>', txt, re.S)
        if not target:
            print('SELF-TEST FAILED: could not find base <style name="Control"> to hide',
                  file=sys.stderr)
            return 1
        open(styles, 'w', encoding='utf-8', newline='\n').write(
            txt[:target.start()] + '<!-- parity probe: Control hidden -->'
            + txt[target.end():])
        if not _expect_red('base <style name="Control"> was removed',
                           ['style Control', 'values-television']):
            return 1
        print('   OK    hiding base Control turned the gate red and named the layouts')
    finally:
        shutil.move(backup, styles)
    print()
    return 0


def main(argv):
    verbose = '--verbose' in argv
    if '--self-test' in argv:
        return run_self_test()
    idx = build_index()
    refs = collect_refs()
    allow = load_allowlist()
    if allow is None:
        raise SystemExit('ERROR: missing allowlist: %s' % ALLOWLIST)
    violations, external, unregistered = scan(idx, refs, allow)
    return report(violations, external, unregistered, len(refs), verbose)


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
