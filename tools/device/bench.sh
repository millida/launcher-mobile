#!/usr/bin/env bash
set -euo pipefail
profile="${1:?profile id, e.g. test-1.21.11-vanilla}"
spec="${2:?pack spec, e.g. version:1.21.11}"
settle="${3:-60}"
here="$(cd "$(dirname "$0")" && pwd)"
mdev() { bun "$here/mdev.ts" "$@"; }

mdev stop
mdev sh "run-as ${MDEV_PACKAGE:-net.millida.launcher} sh -c 'cd files/game/profiles/$profile && rm -rf saves && mkdir saves && cp -r bench-base saves/bench'" >/dev/null
mdev cycle "$spec" 100 MillidaQA >/dev/null
mdev key KEYCODE_TAB
mdev key KEYCODE_ENTER
sleep 8
mdev key KEYCODE_TAB
mdev key KEYCODE_TAB
mdev key KEYCODE_ENTER
sleep "$settle"
mdev shot "bench-$profile-${BENCH_LABEL:-run}"
mdev sh "run-as ${MDEV_PACKAGE:-net.millida.launcher} grep -c \"joined the game\" files/game/profiles/$profile/logs/latest.log || true" | sed "s/^/joined: /"
for round in 1 2 3; do
  mdev fps 6 | head -2 | tr '\n' ' '
  echo
done
mdev mem | tail -2
