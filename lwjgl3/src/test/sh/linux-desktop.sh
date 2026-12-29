#!/usr/bin/env bash
# Exercise an extracted archive without touching the user's application menu.
set -euo pipefail
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
export XDG_DATA_HOME="$temp/local data"
app="$temp/Open Reunion 100%"
cp -a -- "$1" "$app"
test -x "$app/open-reunion"
test -x "$app/desktop-integration"
file="$XDG_DATA_HOME/applications/org.openreunion.desktop"
"$app/desktop-integration" install
grep -Fx "Exec=/usr/bin/env \"$temp/Open Reunion 100%%/open-reunion\"" "$file"
grep -Fx 'StartupWMClass=org.openreunion' "$file"
grep -Fx 'Icon=org.openreunion' "$file"
if command -v desktop-file-validate >/dev/null; then
    desktop-file-validate "$file"
fi
for size in 16 32 48 128 256; do
    icon="icons/hicolor/${size}x${size}/apps/org.openreunion.png"
    cmp "$app/share/$icon" "$XDG_DATA_HOME/$icon"
done
# Exercise the desktop parser too. Some implementations check the executable
# before expanding doubled percent signs. Run a stub only in the test copy.
if command -v gio >/dev/null; then
    mv "$app/open-reunion" "$app/launcher"
    printf '%s\n' '#!/bin/sh' 'touch "$XDG_DATA_HOME/launched"' > "$app/open-reunion"
    chmod +x "$app/open-reunion"
    gio launch "$file"
    for attempt in {1..50}; do
        [[ -f $XDG_DATA_HOME/launched ]] && break
        sleep 0.1
    done
    test -f "$XDG_DATA_HOME/launched"
    mv "$app/launcher" "$app/open-reunion"
fi
mv "$app" "$temp/moved"
"$temp/moved/desktop-integration" install
grep -Fx "Exec=/usr/bin/env \"$temp/moved/open-reunion\"" "$file"
"$temp/moved/desktop-integration" remove
test ! -e "$file"
test ! -e "$XDG_DATA_HOME/$icon"
# A distribution-managed icon link with the same name belongs to someone else.
ln -s "/usr/share/$icon" "$XDG_DATA_HOME/$icon"
if "$temp/moved/desktop-integration" install; then
    echo "Unexpected overwrite of an existing link" >&2
    exit 1
fi
test "$(readlink "$XDG_DATA_HOME/$icon")" = "/usr/share/$icon"
test ! -e "$file"
