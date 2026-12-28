#!/bin/sh
# Builds the iOS app (joi-ios) for the App Store and, with --upload, sends it to App Store Connect for TestFlight.
# See manual/developer/ios-app.md → TestFlight. Needs Xcode (signed in to the team's Apple ID, or an App Store Connect API key), XcodeGen and npm.
#
#   tools/testflight_ios.sh                     renderer page, xcodegen, archive, export a signed .ipa (nothing leaves the Mac)
#   tools/testflight_ios.sh --upload            the same, then the upload to App Store Connect; the POM's ios.buildNumber is set to the build
#   tools/testflight_ios.sh --no-build ...      export (or upload) the archive already in the output folder
#   tools/testflight_ios.sh --build-number N    this build number instead of the next one
#
# The version is ios.marketingVersion of joi-ios/pom.xml (or JOI_IOS_VERSION). The build number is the date and a counter, YYYYMMDDnn:
# the first of today, or one more than ios.buildNumber of the POM (the last build uploaded) when that is already today's. App Store Connect
# refuses a build number it already has for the version.
#
# Nothing personal is in Git; the script finds it or takes it from the environment:
#   JOI_IOS_TEAM       the team id; default: the only team of Xcode's accounts on this Mac
#   JOI_IOS_OUT        the output folder (archive, .ipa); default joi-ios/target/testflight
#   JOI_ASC_KEY_PATH, JOI_ASC_KEY_ID, JOI_ASC_ISSUER
#                      an App Store Connect API key (.p8, its Key ID, the issuer id), used instead of Xcode's account for signing and upload
#   JAVA_HOME          not needed: Maven is not run (the renderer page is built with npm, as joi-ios/pom.xml does)
set -e
cd "$(dirname "$0")/../joi-ios"

build=1
upload=0
number=""
while [ $# -gt 0 ]; do
    case "$1" in
        --no-build) build=0 ;;
        --upload) upload=1 ;;
        --build-number) shift; number="$1" ;;
        *) echo "unknown option: $1" >&2; exit 2 ;;
    esac
    shift
done

tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

pom_property() {
    /usr/bin/python3 -I - pom.xml "$1" <<'EOF'
import re, sys
m = re.search(r"<%s>([^<]*)</%s>" % (sys.argv[2], sys.argv[2]), open(sys.argv[1]).read())
print(m.group(1) if m else "")
EOF
}

team="$JOI_IOS_TEAM"
if [ -z "$team" ]; then
    defaults export com.apple.dt.Xcode - 2>/dev/null >"$tmp/xcode.plist" || true
    /usr/bin/python3 -I - "$tmp/xcode.plist" >"$tmp/teams" <<'EOF' || true
import plistlib, sys
d = plistlib.load(open(sys.argv[1], "rb")).get("IDEProvisioningTeamByIdentifier", {})
seen = set()
for account in d.values():
    for t in account:
        if t.get("teamID") not in seen:
            seen.add(t.get("teamID"))
            print(t.get("teamID"), t.get("teamName", ""))
EOF
    case "$(wc -l <"$tmp/teams" | tr -d ' ')" in
        1) team="$(cut -d' ' -f1 "$tmp/teams")" ;;
        0) echo "no signing team: sign in to the team's Apple ID in Xcode → Settings → Accounts (or set JOI_IOS_TEAM)" >&2; exit 1 ;;
        *) echo "several teams, set JOI_IOS_TEAM to one of:" >&2; cat "$tmp/teams" >&2; exit 1 ;;
    esac
fi

auth=""
if [ -n "$JOI_ASC_KEY_PATH" ]; then
    if [ -z "$JOI_ASC_KEY_ID" ] || [ -z "$JOI_ASC_ISSUER" ]; then
        echo "JOI_ASC_KEY_PATH needs JOI_ASC_KEY_ID and JOI_ASC_ISSUER" >&2; exit 1
    fi
    auth="-authenticationKeyPath $JOI_ASC_KEY_PATH -authenticationKeyID $JOI_ASC_KEY_ID -authenticationKeyIssuerID $JOI_ASC_ISSUER"
fi

version="${JOI_IOS_VERSION:-$(pom_property ios.marketingVersion)}"
if [ -z "$number" ]; then
    last="$(pom_property ios.buildNumber)"
    number="$(date +%Y%m%d)01"
    if [ -n "$last" ] && [ "$last" -ge "$number" ]; then
        number=$((last + 1))
    fi
fi

out="${JOI_IOS_OUT:-target/testflight}"
archive="$out/Joi.xcarchive"
echo "Joi $version ($number), team $team, into $out"

if [ "$build" = 1 ]; then
    # the renderer page, as the Maven build does it (joi-ios/pom.xml)
    (cd ../joi-node/src/main/renderer && npm install --prefer-offline --no-audit --no-fund && npm run build)
    rsync -a --delete ../joi-node/src/main/renderer/dist/ App/Renderer/
    xcodegen generate --spec project.yml
    rm -rf "$archive"
    # $auth is split on purpose: its words are options
    # shellcheck disable=SC2086
    xcodebuild -project Joi.xcodeproj -scheme Joi -configuration Release \
        -destination "generic/platform=iOS" -derivedDataPath "$out/DerivedData" \
        -archivePath "$archive" -allowProvisioningUpdates $auth \
        DEVELOPMENT_TEAM="$team" MARKETING_VERSION="$version" CURRENT_PROJECT_VERSION="$number" \
        archive
fi
[ -d "$archive" ] || { echo "no $archive: build first (without --no-build)" >&2; exit 1; }

# the number the archive really has (with --no-build it is the one it was built with)
number="$(/usr/libexec/PlistBuddy -c 'Print :ApplicationProperties:CFBundleVersion' "$archive/Info.plist")"
version="$(/usr/libexec/PlistBuddy -c 'Print :ApplicationProperties:CFBundleShortVersionString' "$archive/Info.plist")"

cp ExportOptions.plist "$tmp/ExportOptions.plist"
/usr/libexec/PlistBuddy -c "Add :teamID string $team" "$tmp/ExportOptions.plist"
if [ "$upload" = 0 ]; then
    /usr/libexec/PlistBuddy -c "Set :destination export" "$tmp/ExportOptions.plist"
fi
rm -rf "$out/export"
# shellcheck disable=SC2086
xcodebuild -exportArchive -archivePath "$archive" -exportOptionsPlist "$tmp/ExportOptions.plist" \
    -exportPath "$out/export" -allowProvisioningUpdates $auth

if [ "$upload" = 1 ]; then
    # the last build uploaded, so that the next one takes a higher number
    /usr/bin/python3 -I - pom.xml "$number" <<'EOF'
import re, sys
path, number = sys.argv[1], sys.argv[2]
text = open(path).read()
open(path, "w").write(re.sub(r"<ios.buildNumber>[^<]*</ios.buildNumber>", "<ios.buildNumber>%s</ios.buildNumber>" % number, text, count=1))
EOF
    echo "Uploaded Joi $version ($number). App Store Connect processes it (minutes); then it is in TestFlight for the internal testers."
    echo "joi-ios/pom.xml's ios.buildNumber is now $number: commit it."
else
    echo "Exported $out/export/Joi.ipa (Joi $version ($number)), not uploaded: run with --no-build --upload to send this archive."
fi
