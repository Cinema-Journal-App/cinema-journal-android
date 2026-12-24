#!/usr/bin/env python3
"""在指定的 Android 12 以上设备测量独立的非调试包。测试结束卸载该包。"""
import argparse
import json
import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

root = Path(__file__).resolve().parents[1]
core = root.parent / 'yingjian-core'
package = 'app.yingjian.android.benchmark'
apk = root / 'app/build/outputs/apk/benchmark/app-benchmark.apk'


def build():
    assets = root / 'app/build/benchmarkAssets'
    assets.mkdir(parents=True, exist_ok=True)
    for n in (1000, 5000):
        with (assets / f'{n}.json').open('wb') as out:
            subprocess.run([sys.executable, core / 'scripts/make-test-library.py', str(n)], stdout=out, check=True)
    shutil.copy2(core / 'fixtures/tickets/camera.jpg', assets)
    subprocess.run(['scripts/build.sh', ':app:assembleBenchmark'], cwd=root, check=True)


def adb(*args, timeout=90):
    return subprocess.check_output(['adb', '-s', options.device, *map(str, args)], text=True, timeout=timeout).strip()


def instrument(count, mode):
    data = adb('shell', 'am', 'instrument', '-w', '-e', 'mode', mode, '-e', 'count', count,
               package + '/app.yingjian.android.Performance')
    found = re.search(r'^INSTRUMENTATION_RESULT: report=(.+)$', data, re.M)
    if not found or 'INSTRUMENTATION_CODE: -1' not in data:
        raise RuntimeError(data)
    return json.loads(found[1])


def measure(count):
    instrument(count, 'seed')
    first = []
    for _ in range(3):
        launch = adb('shell', 'am', 'start', '-W', '-S', '-n', package + '/app.yingjian.android.MainActivity')
        if 'LaunchState: COLD' not in launch:
            raise RuntimeError(launch)
        first.append(int(re.search(r'TotalTime: (\d+)', launch)[1]))
        time.sleep(1.6)
    stats = instrument(count, 'measure')
    stats['firstFrameMs'] = first
    return stats


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('device', help='adb devices 中的目标序列号')
    parser.add_argument('--skip-build', action='store_true', help='直接使用上次编译的测量包')
    parser.add_argument('--output', type=Path, default=root / 'build/measure.json')
    options = parser.parse_args()
    if adb('shell', 'pm', 'list', 'packages', package):
        sys.exit('设备上已有影见测量，请先移除旧测量包。')
    api = int(adb('shell', 'getprop', 'ro.build.version.sdk'))
    if api < 31:
        sys.exit('FrameMetrics 的 GPU 耗时需要 Android 12 或更高版本。')
    if not options.skip_build:
        build()
    result = dict(model=adb('shell', 'getprop', 'ro.product.model'), api=api,
                  abi=adb('shell', 'getprop', 'ro.product.cpu.abi'), runs=[])
    options.output.parent.mkdir(exist_ok=True, parents=True)
    print('请在设备上确认安装影见测量。', flush=True)
    subprocess.run(['adb', '-s', options.device, 'install', apk], check=True)
    try:
        for n in (1000, 5000):
            print(f'测量 {n} 场', flush=True)
            result['runs'].append(measure(n))
            options.output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n')
    finally:
        print('卸载影见测量', adb('uninstall', package), flush=True)
    print(options.output)
