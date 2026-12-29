Open Reunion
============

Open Reunion is an open-source engine reimplementation for Reunion (1994).
Running the game requires your own read-only copy of the original DOS release
(Floppy or Official English CD); no original game files or media are included.

Quick Start
-----------
1. Launch Open Reunion:
   - Windows (Installer): Run Open Reunion from the Start Menu.
     (Windows SmartScreen may show a one-time prompt for unsigned releases:
     click "More info" -> "Run anyway".)
   - Windows (Portable no-JRE .7z): Requires Java 25+ installed on PATH or
     JAVA_HOME. Run open-reunion.cmd (set OPEN_REUNION_CONSOLE=1 in a terminal
     for console diagnostics). For a custom shortcut, select open-reunion.ico
     from the same folder as the launcher.
   - macOS (.dmg): Open the disk image and drag Open Reunion.app into
     Applications. Because releases are not yet Apple-notarised, clear the
     download quarantine attribute before first launch in Terminal:
       xattr -cr "/Applications/Open Reunion.app"
     (The -no-jre edition requires an ARM64 Java 25+ runtime installed.)
   - Linux (.tar.xz): Extract the archive and run ./open-reunion.
     (The -no-jre edition requires Java 25+ on PATH or JAVA_HOME.)
     To register the menu entry and icons for your account, run
     ./desktop-integration install from the extracted folder. Run it again
     after moving the folder. Run ./desktop-integration remove to unregister.
     Both editions share one registration. Direct launch requires no setup.

2. On the startup screen, click "Select Media Directory" and choose the folder
   containing your original Reunion installation (read-only).

Optional Command-Line Flags
---------------------------
  --media-dir <dir>         Select original media directory at startup
  --config-dir <dir>        Override preferences directory
  --save-dir <dir>          Override campaign save directory
  --scaling <mode>          Override display scaling filter for this session
                            (nearest, pixel-art, integer, bilinear, bicubic,
                            jinc, easu, dedither, crt-grille, crt-shadow, xbr,
                            super-xbr, crt-halation, scalefx)
  --ephemeral-preferences   Do not read or write preferences.json

Default User Directories
------------------------
- Windows:
  - Config: %APPDATA%\Open Reunion
  - Saves:  %LOCALAPPDATA%\Open Reunion\saves
  - Logs:   %LOCALAPPDATA%\Open Reunion\logs
- macOS:
  - Config: ~/Library/Application Support/Open Reunion
  - Saves:  ~/Library/Application Support/Open Reunion/saves
  - Logs:   ~/Library/Logs/Open Reunion
- Linux:
  - Config: $XDG_CONFIG_HOME/open-reunion (fallback ~/.config/open-reunion)
  - Saves:  $XDG_STATE_HOME/open-reunion/saves (fallback ~/.local/state/open-reunion/saves)
  - Logs:   $XDG_STATE_HOME/open-reunion/logs (fallback ~/.open-reunion/logs)

JVM Overrides & In-Game Settings
--------------------------------
Pass custom JVM options via the OPEN_REUNION_OPTS environment variable on
portable/no-JRE launchers (for example -Dopenreunion.logLevel=DEBUG or
-Dopenreunion.scaling=pixel-art). Press F12 in-game to open the Settings
overlay to switch scaling filters and language live.

Licensing & Notices
-------------------
- Open Reunion code is licensed under GNU GPL v3.0 or later (see LICENSE).
- See NOTICE for project, attribution, and original-game trademark notices.
- See THIRD-PARTY-NOTICES.txt (and runtime/legal/ when bundled) for notices
  covering third-party libraries, fonts, and the Java runtime.
