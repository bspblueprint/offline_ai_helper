#!/usr/bin/env bash
# On a test phone with the app and its models in place: does the live chat get sound from the microphone behind another app?
# Run from outside the app, because Android counts an app under test as one that is on the screen.
set -euo pipefail
p=com.bspblueprint.aihelper; title="Thunai live chat"
seen=$(mktemp)
# into a file first: a pipe that is closed early counts as an error here
look() { adb shell dumpsys "$@" | tr -d '\r' > "$seen"; }
wait_for() {
  local what=$1 s=$2; shift 2
  for _ in $(seq "$s"); do if "$@"; then return 0; fi; sleep 1; done
  echo "::error::$what took too long"
  look audio; grep -F "$p" "$seen" | tail -5 || true
  look window windows; grep -A25 -F "$title" "$seen" | head -60 || true
  look activity activities; grep ResumedActivity "$seen" || true
  exit 1
}
# Android's own word on the recording that runs now: silenced or not
recording() { look audio; { grep -F "pack:$p" "$seen" | grep -oE "silenced:(true|false)" | tail -1 | cut -d: -f2; } || true; }
hears() { [ "$(recording)" = false ]; }
# Android 15 gives a hidden app silence; Android 11 doesn't even let it begin the next recording
none=0
deaf() { case "$(recording)" in true) return 0 ;; false) none=0; return 1 ;; *) none=$((none + 1)); [ $none -ge 10 ] ;; esac; }
frame() { look window windows; { grep -A40 -F "$title}" "$seen" | grep -oE "\bm?[fF]rame=\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]" | sed -n 1p | grep -oE "[0-9]+" | tr '\n' ' '; } || true; }
bubble() { [ -n "$(frame)" ]; }
no_bubble() { [ -z "$(frame)" ]; }
thunai_in_front() { look activity activities; grep ResumedActivity "$seen" | sed -n 1p | grep -F "$p" > /dev/null; }

adb shell pm grant $p android.permission.RECORD_AUDIO
adb shell appops set $p SYSTEM_ALERT_WINDOW allow
# not Settings: Android hides what floats over its own settings
other_app() { adb shell am start -W -a android.intent.action.DIAL > /dev/null; }
loaded() { adb logcat -d -s AiHelper > "$seen"; grep "models loaded" "$seen" > /dev/null; }
begin() {
  adb shell am force-stop $p; adb logcat -c
  adb shell am start -W -n $p/.MainActivity > /dev/null
  wait_for "loading the models" 120 loaded
  sleep 4
  adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null
  # shellcheck disable=SC2046
  adb shell input tap $(adb exec-out cat /data/local/tmp/ui.xml | grep -oE '<node[^>]*content-desc="Live voice chat"[^>]*>' | grep -oE 'bounds="[^"]*"' | grep -oE "[0-9]+" | tr '\n' ' ' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}')
  wait_for "the live chat's microphone" 30 hears
}

begin
other_app
wait_for "the bubble" 10 bubble
n=0
for i in 1 2 3 4 5 6; do sleep 5; r=$(recording); if [ "$r" = false ]; then n=$((n + 1)); fi; echo "behind the phone app for $((i * 5)) s, silenced: ${r:-between two recordings}"; [ "$r" != true ] || { echo "::error::Android silences the live chat behind another app"; exit 1; }; done
[ $n -ge 3 ] || { echo "::error::it hardly records behind another app"; exit 1; }
wait_for "the microphone behind the phone app" 10 hears
look activity services $p; grep -E "ServiceRecord|isForeground|types=" "$seen" || true
read -r x1 y1 x2 y2 <<< "$(frame)"; echo "the bubble is at $x1,$y1 to $x2,$y2"
adb shell input tap $(((x1 + x2) / 2)) $((y1 + (y2 - y1) / 4))
wait_for "coming back with a tap" 10 thunai_in_front
wait_for "the bubble's end" 10 no_bubble; hears || wait_for "the microphone at the front" 10 hears
other_app
wait_for "the bubble" 10 bubble; read -r x1 y1 x2 y2 <<< "$(frame)"
adb shell input tap $(((x1 + x2) / 2)) $((y2 - (y2 - y1) / 5))
wait_for "ending with the red button" 10 no_bubble
sleep 2; [ -z "$(recording)" ] || { echo "::error::it still records after the end"; exit 1; }
if thunai_in_front; then echo "::error::the end brought Thunai to the front"; exit 1; fi

# that this sees a difference: without the service, Android gives the hidden app no sound, as it did before there was one
adb root > /dev/null; adb wait-for-device; sleep 2
begin
# it says that it stopped it, and gives an error code all the same
adb shell am stopservice -n $p/.TalkService || true
other_app
wait_for "silence without the service" 90 deaf
echo "without the service: no sound from the microphone"
adb shell am force-stop $p
echo "The live chat hears behind another app."
