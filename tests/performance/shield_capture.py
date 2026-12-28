"""Collect read-only MultiView diagnostics for a timed physical NVIDIA Shield run."""
import argparse
import csv
import datetime
import pathlib
import re
import subprocess
import time


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="Shield serial as shown by adb devices")
    parser.add_argument("--out", type=pathlib.Path, required=True, help="New capture directory")
    parser.add_argument("--minutes", type=int, default=120)
    args = parser.parse_args()
    if args.minutes <= 0:
        parser.error("--minutes must be positive")
    adb = ["adb", "-s", args.serial]
    package = "com.niteowltv.player"

    def query(*command, allow_absent=False):
        result = subprocess.run(adb + list(command), capture_output=True, text=True, timeout=30)
        if allow_absent and result.returncode == 1 and not result.stderr.strip():
            return ""
        if result.returncode:
            raise RuntimeError("ADB command failed: " + " ".join(command))
        return result.stdout.strip()

    model = query("shell", "getprop", "ro.product.model")
    if "SHIELD" not in model.upper() or query("shell", "getprop", "ro.kernel.qemu") == "1":
        parser.error("Select the physical NVIDIA Shield used for acceptance.")
    info = query("shell", "dumpsys", "package", package)
    version = re.search(r"\bversionName=([^\s]+)", info)
    if not version or version[1] != "2.2.14":
        parser.error("The selected device must have NITEOWL TV 2.2.14 installed.")
    args.out.mkdir(parents=True, exist_ok=False)
    start = time.monotonic()
    end = start + args.minutes * 60
    stamp = datetime.datetime.now(datetime.timezone.utc).isoformat()
    (args.out / "run.txt").write_text(f"Device {model}\nVersion {version[1]}\nUTC start {stamp}\n")
    print(f"Recording {args.minutes} minutes from {model}. Open MultiView now.", flush=True)
    with (args.out / "multiview.log").open("w") as log, (args.out / "memory.csv").open("w", newline="") as memory:
        proc = subprocess.Popen(adb + ["logcat", "-v", "threadtime", "-T", "1", "NiteOwlMulti:I", "*:S"],
                                stdout=log, stderr=subprocess.STDOUT)
        try:
            writer = csv.writer(memory)
            writer.writerow(["elapsed_s", "process_present", "total_pss_kib"])
            while True:
                elapsed = round(time.monotonic()-start)
                alive = bool(query("shell", "pidof", package, allow_absent=True))
                pss = ""
                if alive:
                    dump = query("shell", "dumpsys", "meminfo", package)
                    match = re.search(r"TOTAL PSS:\s*(\d+)", dump) or re.search(r"^\s*TOTAL\s+(\d+)\b", dump, re.M)
                    if match:
                        pss = match[1]
                writer.writerow([elapsed, int(alive), pss])
                memory.flush()
                if proc.poll() is not None:
                    raise RuntimeError("ADB log capture ended. Keep this partial run and record the disconnect.")
                remaining = end-time.monotonic()
                if remaining <= 0:
                    break
                time.sleep(min(60, remaining))
            (args.out / "ui-frames.txt").write_text(query("shell", "dumpsys", "gfxinfo", package))
        finally:
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait()


if __name__ == "__main__":
    main()
