#!/bin/sh
# Builds the iOS app (joi-ios) for a physical iPhone plugged into this Mac (or paired over Wi-Fi), installs it and launches it.
# See manual/developer/ios-app.md → On a phone. Needs Xcode (signed in to an Apple ID: Settings → Accounts), XcodeGen and npm.
#
#   tools/install_ios_device.sh                 renderer page, xcodegen, xcodebuild for the phone, install, launch
#   tools/install_ios_device.sh --no-build      install and launch what joi-ios/target/DeviceData already holds
#   tools/install_ios_device.sh --no-launch     install only
#   tools/install_ios_device.sh --list          the devices Xcode sees, and the signing teams of this Mac
#
# Nothing personal is in Git; the script finds or takes it from the environment:
#   JOI_IOS_DEVICE     the phone (UDID or name); default: the only available physical iPhone or iPad
#   JOI_IOS_TEAM       the signing team id; default: the only team of Xcode's accounts on this Mac
#   JOI_IOS_BUNDLE_ID  the bundle id; default io.github.enerccio.joi (a free Personal Team may need a unique one)
set -e
cd "$(dirname "$0")/../joi-ios"

build=1
launch=1
list=0
while [ $# -gt 0 ]; do
    case "$1" in
        --no-build) build=0 ;;
        --no-launch) launch=0 ;;
        --list) list=1 ;;
        *) echo "unknown option: $1" >&2; exit 2 ;;
    esac
    shift
done

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

# the teams Xcode knows (its accounts), as "<id> <name>" lines
teams() {
    defaults export com.apple.dt.Xcode - 2>/dev/null >"$tmp/xcode.plist" || return 0
    /usr/bin/python3 -I - "$tmp/xcode.plist" <<'EOF'
import plistlib, sys
d = plistlib.load(open(sys.argv[1], "rb")).get("IDEProvisioningTeamByIdentifier", {})
seen = set()
for account in d.values():
    for t in account:
        if t.get("teamID") not in seen:
            seen.add(t.get("teamID"))
            print(t.get("teamID"), t.get("teamName", ""))
EOF
}

# the physical devices that are ready, as "<udid> <name>" lines
devices() {
    xcrun devicectl list devices --json-output "$tmp/devices.json" >/dev/null 2>&1 || return 0
    /usr/bin/python3 -I - "$tmp/devices.json" <<'EOF'
import json, sys
for d in json.load(open(sys.argv[1]))["result"]["devices"]:
    hw, props, conn = d.get("hardwareProperties", {}), d.get("deviceProperties", {}), d.get("connectionProperties", {})
    if hw.get("reality") != "physical" or hw.get("platform") != "iOS":
        continue
    if conn.get("pairingState") != "paired":
        continue
    print(hw.get("udid"), props.get("name", ""))
EOF
}

if [ "$list" = 1 ]; then
    xcrun devicectl list devices
    echo; echo "Signing teams:"; teams
    exit 0
fi

device="$JOI_IOS_DEVICE"
if [ -z "$device" ]; then
    devices >"$tmp/found"
    case "$(wc -l <"$tmp/found" | tr -d ' ')" in
        0) echo "no paired iPhone: plug it in, unlock it and tap Trust (or set JOI_IOS_DEVICE)" >&2; exit 1 ;;
        1) device="$(cut -d' ' -f1 "$tmp/found")"; echo "Device: $(cut -d' ' -f2- "$tmp/found") ($device)" ;;
        *) echo "several devices, set JOI_IOS_DEVICE to one of:" >&2; cat "$tmp/found" >&2; exit 1 ;;
    esac
fi

# Developer Mode is the user's to turn on (the phone restarts and asks for its passcode)
xcrun devicectl device info details --device "$device" --json-output "$tmp/details.json" >/dev/null 2>&1 || true
mode="$(/usr/bin/python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))["result"]["deviceProperties"].get("developerModeStatus",""))' "$tmp/details.json" 2>/dev/null || true)"
if [ "$mode" = "disabled" ]; then
    echo "Developer Mode is off on the phone: Settings → Privacy & Security → Developer Mode → on, restart, confirm; then run this again" >&2
    echo "(the switch only shows once Xcode has seen the phone; this script has, by now)" >&2
    exit 1
fi

team="$JOI_IOS_TEAM"
if [ -z "$team" ]; then
    teams >"$tmp/teams"
    case "$(wc -l <"$tmp/teams" | tr -d ' ')" in
        0) echo "no signing team: sign in to your Apple ID in Xcode → Settings → Accounts (or set JOI_IOS_TEAM)" >&2; exit 1 ;;
        1) team="$(cut -d' ' -f1 "$tmp/teams")"; echo "Team: $(cut -d' ' -f2- "$tmp/teams") ($team)" ;;
        *) echo "several teams, set JOI_IOS_TEAM to one of:" >&2; cat "$tmp/teams" >&2; exit 1 ;;
    esac
fi

bundle="${JOI_IOS_BUNDLE_ID:-io.github.enerccio.joi}"
derived="target/DeviceData"
app="$derived/Build/Products/Debug-iphoneos/Joi.app"

if [ "$build" = 1 ]; then
    # the renderer page, as the Maven build does it (joi-ios/pom.xml)
    (cd ../joi-node/src/main/renderer && npm install --prefer-offline --no-audit --no-fund && npm run build)
    rsync -a --delete ../joi-node/src/main/renderer/dist/ App/Renderer/
    xcodegen generate --spec project.yml
    # automatic signing: Xcode makes the development certificate and profile, and registers the phone with the team
    xcodebuild -project Joi.xcodeproj -scheme Joi -configuration Debug \
        -destination "id=$device" -derivedDataPath "$derived" \
        -allowProvisioningUpdates -allowProvisioningDeviceRegistration \
        DEVELOPMENT_TEAM="$team" PRODUCT_BUNDLE_IDENTIFIER="$bundle" \
        build
fi
[ -d "$app" ] || { echo "no $app: build first (without --no-build)" >&2; exit 1; }

xcrun devicectl device install app --device "$device" "$app"
if [ "$launch" = 1 ]; then
    if ! xcrun devicectl device process launch --device "$device" --terminate-existing "$bundle"; then
        echo "The launch failed. With a free or new developer profile, trust it on the phone once:" >&2
        echo "Settings → General → VPN & Device Management → Apple Development: ... → Trust, then run with --no-build." >&2
        exit 1
    fi
fi
