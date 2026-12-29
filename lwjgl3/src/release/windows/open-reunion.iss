[Setup]
AppId={{9A6E7D1B-4C24-4B7A-9B0D-7B4F5B683A21}
AppName=Open Reunion
AppVersion={#AppVersion}
AppVerName=Open Reunion {#AppVersion}
VersionInfoVersion={#NumericVersion}
AppPublisher=Open Reunion
AppPublisherURL=https://github.com/open-reunion/open-reunion
AppSupportURL=https://github.com/open-reunion/open-reunion
DefaultDirName={autopf}\Open Reunion
DefaultGroupName=Open Reunion
AllowNoIcons=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
LicenseFile={#SourceDir}\LICENSE
SetupIconFile={#IconFile}
UninstallDisplayIcon={app}\Open Reunion.exe
OutputDir={#OutputDir}
OutputBaseFilename={#OutputBaseFilename}
Compression=lzma2/ultra64
SolidCompression=yes
WizardStyle=modern

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[InstallDelete]
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\Open Reunion"; Filename: "{app}\Open Reunion.exe"
Name: "{group}\{cm:UninstallProgram,Open Reunion}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\Open Reunion"; Filename: "{app}\Open Reunion.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\Open Reunion.exe"; Description: "{cm:LaunchProgram,Open Reunion}"; Flags: nowait postinstall skipifsilent
