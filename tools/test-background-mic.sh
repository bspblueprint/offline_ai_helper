#!/usr/bin/env bash
# On a test phone with the app and its models in place: does the live chat get sound from the microphone behind another app?
# Run from outside the app, because Android counts an app under test as one that is on the screen.
set -euo pipefail
p=com.bspblueprint.aihelper; title="Thunai live chat"
wait_for() { local what=$1 s=$2; shift 2; for _ in $(seq "$s"); do if "$@"; then return 0; fi; sleep 1; done; echo "::error::$what took too long"; adb shell dumpsys audio | grep -F "$p" | tail -5 || true; exit 1; }
# Android's own word on each recording of the app: silenced or not
recording() { adb shell dumpsys audio | tr -d '\r' | grep -F "pack:$p" | grep -oE "silenced:? ?(true|false)" | tail -1 | grep -oE "true|false" || true; }
hears() { [ "$(recording)" = false ]; }
silenced() { [ "$(recording)" = true ]; }
frame() { adb shell dumpsys window windows | tr -d '\r' | grep -A40 -F "$title}" | grep -oE "[^a-zA-Z]frame=\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]" | head -1 | grep -oE "[0-9]+" | tr '\n' ' ' || true; }
bubble() { [ -n "$(frame)" ]; }
no_bubble() { [ -z "$(frame)" ]; }
front() { adb shell dumpsys activity activities | tr -d '\r' | grep -m1 ResumedActivity || true; }
thunai_in_front() { front | grep -q "$p"; }

adb shell pm grant $p android.permission.RECORD_AUDIO
adb shell appops set $p SYSTEM_ALERT_WINDOW allow
begin() {
  adb shell am force-stop $p; adb logcat -c
  adb shell am start -W -n $p/.MainActivity > /dev/null
  wait_for "loading the models" 120 bash -c 'adb logcat -d -s AiHelper | grep -q "models loaded"'
  sleep 4
  adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null
  # shellcheck disable=SC2046
  adb shell input tap $(adb shell cat /data/local/tmp/ui.xml | grep -oE '<node[^>]*content-desc="Live voice chat"[^>]*>' | grep -oE 'bounds="[^"]*"' | grep -oE "[0-9]+" | tr '\n' ' ' | awk '{print int(($1+$3)/2), int(($2+$4)/2)}')
  wait_for "the live chat's microphone" 30 hears
}

begin
adb shell am start -W -a android.settings.SETTINGS > /dev/null
wait_for "the bubble" 10 bubble
for i in 1 2 3 4 5 6; do sleep 5; r=$(recording); echo "behind Settings for $((i * 5)) s, silenced: ${r:-between two recordings}"; [ "$r" != true ] || { echo "::error::Android silences the live chat behind another app"; exit 1; }; done
wait_for "the microphone behind Settings" 10 hears
adb shell dumpsys activity services $p | tr -d '\r' | grep -E "ServiceRecord|isForeground|types=" | head -6 || true
read -r x1 y1 x2 y2 <<< "$(frame)"; echo "the bubble is at $x1,$y1 to $x2,$y2"
adb shell input tap $(((x1 + x2) / 2)) $((y1 + (y2 - y1) / 4))
wait_for "coming back with a tap" 10 thunai_in_front
wait_for "the bubble's end" 10 no_bubble; hears || wait_for "the microphone at the front" 10 hears
adb shell am start -W -a android.settings.SETTINGS > /dev/null
wait_for "the bubble" 10 bubble; read -r x1 y1 x2 y2 <<< "$(frame)"
adb shell input tap $(((x1 + x2) / 2)) $((y2 - (y2 - y1) / 5))
wait_for "ending with the red button" 10 no_bubble
sleep 2; [ -z "$(recording)" ] || { echo "::error::it still records after the end"; exit 1; }
if thunai_in_front; then echo "::error::the end brought Thunai to the front"; exit 1; fi

# that this sees a difference: without the service, Android gives the hidden app silence, as it did before there was one
adb root > /dev/null; adb wait-for-device; sleep 2
begin
adb shell am stopservice -n $p/.TalkService
adb shell am start -W -a android.settings.SETTINGS > /dev/null
wait_for "silence without the service" 60 silenced
echo "without the service: silenced"
adb shell am force-stop $p
echo "The live chat hears behind another app."
