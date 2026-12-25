set -o pipefail
mkdir -p out; exec > >(tee out/log.txt) 2>&1
p=com.bspblueprint.aihelper
yes 2>/dev/null | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --install "cmake;3.31.6" "ndk;27.2.12479018" > /dev/null
tools/get-libs.sh > /dev/null
export GITHUB_REF=refs/pull/26/merge
tools/gradle.sh -q assembleRelease || { echo BUILD FAILED; exit 1; }
aapt=$(ls -d $ANDROID_HOME/build-tools/* | sort -V | tail -1)/aapt2
curl -fsSL -o main.apk https://github.com/bspblueprint/thunai/releases/download/v1.0.68/Thunai-1.0.68.apk
for a in main.apk app/build/outputs/apk/release/app-release.apk; do $aapt dump badging $a | grep -E "^package|application-label:"; done
sudo chmod 666 /dev/kvm
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH" ANDROID_AVD_HOME="$HOME/.android/avd"; mkdir -p "$ANDROID_AVD_HOME"
image="system-images;android-30;google_apis;x86_64"
yes 2>/dev/null | sdkmanager --install emulator platform-tools "$image" > /dev/null
echo no | avdmanager create avd -n phone -k "$image" -d pixel_4 --force > /dev/null
printf 'hw.ramSize=6144\ndisk.dataPartition.size=8G\nhw.cpu.ncore=4\n' >> "$ANDROID_AVD_HOME/phone.avd/config.ini"
nohup emulator -avd phone -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect > emulator.log 2>&1 &
timeout 300 adb wait-for-device
timeout 300 bash -c 'until [ "$(adb shell getprop sys.boot_completed | tr -d "\r")" = 1 ]; do sleep 2; done'
adb install main.apk; adb install app/build/outputs/apk/release/app-release.apk
adb shell pm list packages | grep bspblueprint
adb shell am start -W -n $p/.MainActivity | grep Status; sleep 5
adb shell am start -W -n $p.trial26/$p.MainActivity | grep Status; sleep 8; adb exec-out screencap -p > out/trial-open.png
echo "both running: $(adb shell pidof $p) $(adb shell pidof $p.trial26)"
adb logcat -d | grep -c "FATAL EXCEPTION"
