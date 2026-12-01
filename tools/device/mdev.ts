import { spawnSync } from "node:child_process";
import { existsSync, mkdirSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { homedir } from "node:os";

const PACKAGE = process.env.MDEV_PACKAGE ?? "net.millida.launcher";
const OUT_DIR = resolve(process.env.MDEV_OUT ?? join(process.cwd(), "build", "mdev"));

function adbPath(): string {
  if (process.env.ADB) return process.env.ADB;
  const local = process.env.LOCALAPPDATA ?? join(homedir(), "AppData", "Local");
  const candidates = [
    join(local, "Android", "Sdk", "platform-tools", "adb.exe"),
    join(homedir(), "Android", "Sdk", "platform-tools", "adb"),
  ];
  return candidates.find((path) => existsSync(path)) ?? "adb";
}

const ADB = adbPath();
const SERIAL = process.env.ANDROID_SERIAL;

function adb(args: string[], binary = false): Buffer {
  const full = SERIAL ? ["-s", SERIAL, ...args] : args;
  const result = spawnSync(ADB, full, { maxBuffer: 256 * 1024 * 1024 });
  if (result.status !== 0) {
    throw new Error(`adb ${args.join(" ")} failed: ${result.stderr.toString().trim()}`);
  }
  return binary ? result.stdout : Buffer.from(result.stdout.toString().replace(/\r\n/g, "\n"));
}

function sh(command: string): string {
  return adb(["shell", command]).toString();
}

function stamp(): string {
  return new Date().toISOString().replace(/[:.]/g, "-").slice(0, 19);
}

function ensureOut(): string {
  mkdirSync(OUT_DIR, { recursive: true });
  return OUT_DIR;
}

type Node = { text: string; desc: string; id: string; cls: string; clickable: boolean; x: number; y: number; bounds: string };

function decode(value: string): string {
  return value
    .replace(/&quot;/g, '"')
    .replace(/&apos;/g, "'")
    .replace(/&lt;/g, "<")
    .replace(/&gt;/g, ">")
    .replace(/&#10;/g, " ")
    .replace(/&amp;/g, "&");
}

function dumpUi(): Node[] {
  sh("uiautomator dump /sdcard/mdev-ui.xml >/dev/null");
  const xml = sh("cat /sdcard/mdev-ui.xml");
  const nodes: Node[] = [];
  for (const match of xml.matchAll(/<node ([^>]*?)\/?>/g)) {
    const attrs = match[1] ?? "";
    const pick = (name: string) => decode(new RegExp(`${name}="([^"]*)"`).exec(attrs)?.[1] ?? "");
    const bounds = pick("bounds");
    const nums = /\[(\d+),(\d+)\]\[(\d+),(\d+)\]/.exec(bounds);
    if (!nums) continue;
    const [x1, y1, x2, y2] = nums.slice(1).map(Number) as [number, number, number, number];
    nodes.push({
      text: pick("text"),
      desc: pick("content-desc"),
      id: pick("resource-id"),
      cls: pick("class").split(".").pop() ?? "",
      clickable: pick("clickable") === "true",
      x: Math.round((x1 + x2) / 2),
      y: Math.round((y1 + y2) / 2),
      bounds,
    });
  }
  return nodes;
}

function findNode(query: string, index = 0): Node {
  const needle = query.toLowerCase();
  const nodes = dumpUi();
  const labels = (node: Node) => [node.text.toLowerCase(), node.desc.toLowerCase()];
  const exact = nodes.filter((node) => labels(node).includes(needle) || node.id.toLowerCase().endsWith(needle));
  const partial = nodes.filter((node) => !exact.includes(node) && labels(node).some((label) => label.includes(needle)));
  const node = [...exact, ...partial][index];
  if (!node) throw new Error(`No element matching "${query}" on screen`);
  return node;
}

function screenshot(name?: string): string {
  const file = join(ensureOut(), `${name ?? stamp()}.png`);
  writeFileSync(file, adb(["exec-out", "screencap", "-p"], true));
  return file;
}

function launcherPids(): string[] {
  return sh(`ps -A -o PID,NAME | grep ${PACKAGE} || true`)
    .split("\n")
    .map((line) => line.trim().split(/\s+/)[0] ?? "")
    .filter((pid) => /^\d+$/.test(pid));
}

function logcat(filter?: string, lines = 400): string {
  const pids = launcherPids();
  const scoped = pids.length > 0 ? pids.map((pid) => `--pid=${pid}`).slice(0, 1) : [];
  const text = adb(["logcat", "-d", "-v", "time", "-t", String(lines), ...scoped]).toString();
  if (!filter) return text;
  const pattern = new RegExp(filter, "i");
  return text.split("\n").filter((line) => pattern.test(line)).join("\n");
}

function waitFor(query: string, timeoutSec: number): Node {
  const deadline = Date.now() + timeoutSec * 1000;
  for (;;) {
    try {
      return findNode(query);
    } catch (error) {
      if (Date.now() > deadline) throw error;
      Bun.sleepSync(1000);
    }
  }
}

function runtimeLibrary(name: string): { target: string; backup: string } {
  const relative = name.includes("/") ? name : `native/${name}`;
  return { target: `files/game/runtimes/${relative}`, backup: `files/mdev-backup-${relative.replace(/\//g, "_")}` };
}

function gameLayer(): string {
  const listing = sh("dumpsys SurfaceFlinger --list");
  const wanted = `SurfaceView[${PACKAGE}/net.millida.launcher.GameActivity](BLAST)`;
  for (const raw of listing.split("\n")) {
    const line = raw.replace(/^RequestedLayerState\{/, "").replace(/ parentId=.*$/, "").replace(/\}$/, "").trim();
    if (line.includes(wanted)) return line;
  }
  throw new Error("The game surface is not on screen");
}

function percentile(sorted: number[], share: number): number {
  return sorted[Math.min(sorted.length - 1, Math.floor(sorted.length * share))] ?? 0;
}

function frameStats(seconds: number): string {
  const layer = gameLayer();
  const quoted = `"${layer}"`;
  sh(`dumpsys SurfaceFlinger --latency-clear ${quoted} >/dev/null`);
  Bun.sleepSync(seconds * 1000);
  const rows = sh(`dumpsys SurfaceFlinger --latency ${quoted}`).trim().split("\n").slice(1);
  const presented = rows
    .map((row) => Number(row.trim().split(/\s+/)[1]))
    .filter((value) => Number.isFinite(value) && value > 0 && value < 9e18);
  if (presented.length < 2) return "no frames presented";
  const gaps = presented.slice(1).map((value, index) => (value - (presented[index] ?? value)) / 1e6).sort((a, b) => a - b);
  const span = ((presented.at(-1) ?? 0) - (presented[0] ?? 0)) / 1e9;
  const fps = (presented.length - 1) / span;
  const hitches = gaps.filter((gap) => gap > 100).length;
  return [
    `fps ${fps.toFixed(1)} over ${span.toFixed(1)}s (${presented.length} frames, the layer keeps the last 128)`,
    `frame ms p50 ${percentile(gaps, 0.5).toFixed(1)} p90 ${percentile(gaps, 0.9).toFixed(1)} p99 ${percentile(gaps, 0.99).toFixed(1)} max ${(gaps.at(-1) ?? 0).toFixed(1)}`,
    `hitches over 100 ms: ${hitches}`,
  ].join("\n");
}

function info(): string {
  const props = ["ro.product.marketname", "ro.product.model", "ro.build.version.release", "ro.soc.model", "ro.product.cpu.abilist"];
  const values = props.map((prop) => `${prop}=${sh(`getprop ${prop}`).trim()}`);
  const gpu = sh("dumpsys SurfaceFlinger | grep -m1 GLES || true").trim();
  const mem = sh("grep -E 'MemTotal|MemAvailable' /proc/meminfo").trim();
  const version = sh(`dumpsys package ${PACKAGE} | grep -E 'versionName|versionCode' | head -2`).trim();
  return [...values, gpu, mem, version].join("\n");
}

function memory(): string {
  const pids = launcherPids();
  const rows = pids.map((pid) => {
    const name = sh(`cat /proc/${pid}/cmdline | tr '\\0' ' '`).trim();
    const rss = sh(`grep -E 'VmRSS|VmSwap' /proc/${pid}/status`).replace(/\s+/g, " ").trim();
    return `${pid} ${name} ${rss}`;
  });
  rows.push(sh("grep -E 'MemAvailable|SwapFree' /proc/meminfo").replace(/\s+/g, " ").trim());
  return rows.join("\n");
}

const usage = `mdev <command>
  info                       device, GPU, RAM, launcher version
  shot [name]                screenshot into ${OUT_DIR}
  ui [all]                   visible elements with tap coordinates
  tap <x> <y> | tapt <text> [n]   tap by coordinates or by text/content-desc
  wait <text> [sec]          wait for an element, then print it
  swipe <x1> <y1> <x2> <y2> [ms]
  text <string> | key <KEYCODE>
  back | home
  start | stop | restart     launcher activity control
  log [regex] [lines]        logcat of the launcher process
  crash                      last crash buffer entries
  mem                        RSS of launcher processes and free memory
  top                        CPU usage snapshot
  install <apk>              install over the existing app keeping data
  watch <sec> [step]         screenshots every step seconds for sec seconds
  follow <sec> [step] [stop] print on-screen text whenever it changes, until regex stop matches
  pack <spec> [nick]         debug build: install and start a pack (slug, modrinth:slug, version:26.3[:fabric])
  cycle <spec> [sec] [nick]  debug build: restart, start the pack (or "home": the lobby's Play), wait for the game, wait sec, screenshot
  steps                      debug build: pack test progress lines
  files [dir]                debug build: list the app's files/ directory
  pull <path> [name]         debug build: copy files/<path> into the output directory
  putlib <so> [name]         debug build: replace runtimes/<name> (native/libmobileglues.so by default), keep a backup
  restorelib [name]          debug build: put the original runtime library back
  pref <key> <int>           debug build: set an integer launcher setting (e.g. game-resolution 50)
  fps [sec]                frame rate and hitches of the game surface (up to 128 frames)
  sh <command>               raw shell
env: ANDROID_SERIAL picks the phone, MDEV_PACKAGE=net.millida.launcher.debug targets the debug build`;

function main(argv: string[]): void {
  const [command, ...args] = argv;
  switch (command) {
    case "info":
      console.log(info());
      return;
    case "shot":
      console.log(screenshot(args[0]));
      return;
    case "ui": {
      const nodes = dumpUi().filter((node) => args[0] === "all" || node.text || node.desc || node.clickable);
      for (const node of nodes) {
        const label = node.text || node.desc || node.id || node.cls;
        console.log(`${node.clickable ? "*" : " "} (${node.x},${node.y}) ${node.cls} ${JSON.stringify(label)}`);
      }
      return;
    }
    case "tap":
      sh(`input tap ${Number(args[0])} ${Number(args[1])}`);
      return;
    case "tapt": {
      const node = findNode(args[0] ?? "", Number(args[1] ?? 0));
      sh(`input tap ${node.x} ${node.y}`);
      console.log(`tapped (${node.x},${node.y}) ${JSON.stringify(node.text || node.desc)}`);
      return;
    }
    case "wait": {
      const node = waitFor(args[0] ?? "", Number(args[1] ?? 30));
      console.log(`(${node.x},${node.y}) ${JSON.stringify(node.text || node.desc)}`);
      return;
    }
    case "swipe":
      sh(`input swipe ${args.slice(0, 4).map(Number).join(" ")} ${Number(args[4] ?? 300)}`);
      return;
    case "text":
      sh(`input text '${(args.join(" ")).replace(/'/g, "").replace(/ /g, "%s")}'`);
      return;
    case "key":
      sh(`input keyevent ${args[0]}`);
      return;
    case "back":
      sh("input keyevent KEYCODE_BACK");
      return;
    case "home":
      sh("input keyevent KEYCODE_HOME");
      return;
    case "start":
      sh(`monkey -p ${PACKAGE} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1`);
      return;
    case "stop":
      sh(`am force-stop ${PACKAGE}`);
      return;
    case "restart":
      sh(`am force-stop ${PACKAGE}`);
      sh(`monkey -p ${PACKAGE} -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1`);
      return;
    case "log":
      console.log(logcat(args[0] || undefined, Number(args[1] ?? 400)));
      return;
    case "crash":
      console.log(adb(["logcat", "-d", "-b", "crash", "-v", "time", "-t", "200"]).toString());
      return;
    case "mem":
      console.log(memory());
      return;
    case "top":
      console.log(sh("top -b -n 1 -m 15"));
      return;
    case "install":
      console.log(adb(["install", "-r", "-d", resolve(args[0] ?? "")]).toString());
      return;
    case "watch": {
      const total = Number(args[0] ?? 30);
      const step = Number(args[1] ?? 5);
      const prefix = stamp();
      for (let elapsed = 0; elapsed <= total; elapsed += step) {
        console.log(screenshot(`${prefix}-${String(elapsed).padStart(4, "0")}`));
        if (elapsed + step <= total) Bun.sleepSync(step * 1000);
      }
      return;
    }
    case "follow": {
      const total = Number(args[0] ?? 120);
      const step = Number(args[1] ?? 5);
      const stop = args[2] ? new RegExp(args[2], "i") : undefined;
      const started = Date.now();
      let previous = "";
      while ((Date.now() - started) / 1000 <= total) {
        const texts = dumpUi()
          .map((node) => node.text || node.desc)
          .filter((label) => label.length > 0);
        const current = [...new Set(texts)].join(" | ");
        if (current !== previous) {
          console.log(`[${Math.round((Date.now() - started) / 1000)}s] ${current}`);
          previous = current;
        }
        if (stop && stop.test(current)) return;
        Bun.sleepSync(step * 1000);
      }
      return;
    }
    case "pack": {
      sh(`am start -n ${PACKAGE}/net.millida.launcher.MainActivity >/dev/null`);
      Bun.sleepSync(3000);
      const nick = args[1] ? ` --es nick ${args[1]}` : "";
      sh(`am broadcast -a net.millida.launcher.DEBUG_PACK_TEST -p ${PACKAGE} --es pack '${args[0] ?? ""}'${nick} >/dev/null`);
      console.log(`requested ${args[0]} on ${PACKAGE}; progress: mdev steps`);
      return;
    }
    case "cycle": {
      const spec = args[0] ?? "";
      const settle = Number(args[1] ?? 150);
      sh(`am force-stop ${PACKAGE}`);
      if (spec === "home") {
        sh(`am start -n ${PACKAGE}/net.millida.launcher.MainActivity >/dev/null`);
        const until = Date.now() + 60_000;
        let play: Node | undefined;
        while (!play && Date.now() < until) {
          play = dumpUi().find((node) => node.text === "Играть");
          if (!play) Bun.sleepSync(2000);
        }
        if (!play) throw new Error("No «Играть» on the lobby");
        sh(`input tap ${play.x} ${play.y}`);
      } else {
        main(["pack", spec, ...(args[2] ? [args[2]] : [])]);
      }
      const answers = /^(При использовании приложения|While using the app|Разрешить|Allow|Всё равно играть|Скачать|Понятно|Без мода)$/i;
      const deadline = Date.now() + 600_000;
      while (Date.now() < deadline && !sh("dumpsys activity activities | grep -m1 topResumedActivity || true").includes("GameActivity")) {
        const prompt = dumpUi().find((node) => answers.test(node.text));
        if (prompt) sh(`input tap ${prompt.x} ${prompt.y}`);
        Bun.sleepSync(5000);
      }
      console.log(`game started, waiting ${settle}s`);
      Bun.sleepSync(settle * 1000);
      console.log(screenshot(`cycle-${spec.replace(/[^\w.-]/g, "_")}-${stamp()}`));
      return;
    }
    case "steps":
      console.log(adb(["logcat", "-d", "-s", "millida-test:I", "-v", "time"]).toString());
      return;
    case "files":
      console.log(sh(`run-as ${PACKAGE} ls -la files/${args[0] ?? ""}`));
      return;
    case "pull": {
      const target = join(ensureOut(), (args[1] ?? args[0] ?? "file").split("/").pop() ?? "file");
      writeFileSync(target, adb(["exec-out", "run-as", PACKAGE, "cat", `files/${args[0] ?? ""}`], true));
      console.log(target);
      return;
    }
    case "putlib": {
      const local = resolve(args[0] ?? "");
      const name = args[1] ?? "libmobileglues.so";
      const { target, backup } = runtimeLibrary(name);
      const staged = `/data/local/tmp/mdev-${name.replace(/\//g, "_")}`;
      adb(["push", local, staged]);
      sh(`chmod 644 ${staged}`);
      sh(`run-as ${PACKAGE} sh -c '[ -f ${backup} ] || cp ${target} ${backup}; cp ${staged} ${target} && chmod 700 ${target}'`);
      sh(`run-as ${PACKAGE} sh -c 'rm -f files/game/profiles/*/.mobileglues/glsl_cache.tmp'`);
      console.log(`${name} replaced from ${local}; original kept as ${backup}; shader caches cleared`);
      return;
    }
    case "restorelib": {
      const name = args[0] ?? "libmobileglues.so";
      const { target, backup } = runtimeLibrary(name);
      sh(`run-as ${PACKAGE} sh -c 'cp ${backup} ${target} && rm ${backup}'`);
      console.log(`${name} restored`);
      return;
    }
    case "pref": {
      const [key, value] = args;
      if (!key || value === undefined || !/^[\w.-]+$/.test(key) || !/^-?\d+$/.test(value)) {
        throw new Error("pref <key> <integer>: debug build only, the app is stopped first");
      }
      const file = "shared_prefs/millida-settings.xml";
      sh(`am force-stop ${PACKAGE}`);
      const xml = sh(`run-as ${PACKAGE} cat ${file}`);
      const line = `<int name="${key}" value="${value}" />`;
      const pattern = new RegExp(`<int name="${key}" value="-?\\d+" />`);
      const next = pattern.test(xml) ? xml.replace(pattern, line) : xml.replace("</map>", `    ${line}\n</map>`);
      const staged = "/data/local/tmp/mdev-prefs.xml";
      writeFileSync(join(ensureOut(), "prefs.xml"), next);
      adb(["push", join(ensureOut(), "prefs.xml"), staged]);
      sh(`chmod 644 ${staged}; run-as ${PACKAGE} cp ${staged} ${file}`);
      console.log(`${key} = ${value}`);
      return;
    }
    case "fps":
      console.log(frameStats(Number(args[0] ?? 4)));
      return;
    case "sh":
      console.log(sh(args.join(" ")));
      return;
    default:
      console.log(usage);
      if (command) process.exitCode = 1;
  }
}

main(process.argv.slice(2));
