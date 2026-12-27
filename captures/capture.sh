#!/bin/bash
set -euo pipefail
out="$RUNNER_TEMP/screens"
mkdir -p "$out"
derived="$RUNNER_TEMP/Derived"
udid=$(xcrun simctl list devices available --json | python3 -B tvosApp/NotflixTools/select-simulator.py)
echo "Simulator $udid"
xcrun simctl bootstatus "$udid" -b
common=(-workspace tvosApp/NuvioTV.xcworkspace -scheme NuvioTV-UI -destination "platform=tvOS Simulator,id=$udid" -derivedDataPath "$derived" -parallel-testing-enabled NO -only-testing:NuvioTVUITests/CaptureUITests)
xcodebuild "${common[@]}" build-for-testing ONLY_ACTIVE_ARCH=YES -quiet
xcrun simctl io "$udid" recordVideo --codec=h264 --force "$out/remote.mp4" > "$RUNNER_TEMP/recorder.log" 2>&1 &
rec=$!
stop_recording() {
  kill -INT "$rec" 2>/dev/null || true
  wait "$rec" || true
}
trap stop_recording EXIT
sleep 2
status=0
xcodebuild "${common[@]}" -resultBundlePath "$RUNNER_TEMP/UI.xcresult" test-without-building -collect-test-diagnostics never 2>&1 | tee "$RUNNER_TEMP/ui.log" | grep -E 'NF_SHOT|NF_KEY|Test Case|error:|TEST (SUCCEEDED|FAILED)' || status=$?
stop_recording
trap - EXIT
tail -n 8 "$RUNNER_TEMP/recorder.log"
grep -E 'NF_SHOT|NF_KEY' "$RUNNER_TEMP/ui.log" > "$out/events.txt" || true
xcrun xcresulttool export attachments --path "$RUNNER_TEMP/UI.xcresult" --output-path "$RUNNER_TEMP/attachments" || true
python3 - "$RUNNER_TEMP/attachments" "$out" <<'PY'
import json,re,sys,shutil
from pathlib import Path
src,dst=map(Path,sys.argv[1:])
def visit(v):
    if isinstance(v,list):
        for item in v: visit(item)
    elif isinstance(v,dict):
        if 'exportedFileName' in v:
            name=re.search(r'NF_(\d\d_[a-z]+[0-9]?(?:_[a-z]+)?)',v.get("suggestedHumanReadableName",""))
            file=src/Path(v["exportedFileName"]).name
            if name and file.is_file():
                shutil.copyfile(file,dst/(name[1]+'.png'))
        for item in v.values(): visit(item)
if (src/'manifest.json').exists():
    visit(json.loads((src/'manifest.json').read_text()))
for idx,f in enumerate(sorted(src.glob('*'))):
    if not f.is_file(): continue
    with f.open('rb') as stream: head=stream.read(8)
    if head.startswith(b'\x89PNG') and not any(g.stat().st_size==f.stat().st_size for g in dst.glob('*.png')):
        shutil.copyfile(f,dst/f'capture-{idx}.png')
print("PNG screenshots:",len(list(dst.glob('*.png'))))
PY
tar -cf "$RUNNER_TEMP/screens.tar" -C "$out" .
test -s "$out/remote.mp4" && test "$(find "$out" -name '*.png' | wc -l)" -ge 20
exit "$status"
