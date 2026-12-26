; ISCC /DVersion=1.0.5 /DApp=folder /DCpu=x64|arm64 /DName=file-name /O<out> bbm-play.iss
[Setup]
AppId={{B5E0B6E4-7C1D-4F43-9A35-5D0C6E1B91A7}
AppName=BBM-play
AppVersion={#Version}
AppVerName=BBM-play {#Version}
AppPublisher=xskysharma
AppPublisherURL=https://github.com/xskysharma/bbm-play
VersionInfoVersion={#Version}
DefaultDirName={autopf}\BBM-play
DisableProgramGroupPage=yes
DisableDirPage=auto
; No administrator needed: it installs for the person who runs it.
PrivilegesRequired=lowest
MinVersion=10.0.17763
#if Cpu == "arm64"
ArchitecturesAllowed=arm64
ArchitecturesInstallIn64BitMode=arm64
#else
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
#endif
UninstallDisplayIcon={app}\BBM-play.exe
UninstallDisplayName=BBM-play
SetupIconFile=..\desktop\icons\bbm-play.ico
WizardStyle=modern
Compression=lzma2/ultra64
SolidCompression=yes
CloseApplications=force
OutputBaseFilename={#Name}
LicenseFile=..\LICENSE

[Tasks]
Name: desktopicon; Description: "Put BBM-play on the desktop"

[InstallDelete]
; libraries of an older version must not stay beside the new ones
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "{#App}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs

[Icons]
Name: "{autoprograms}\BBM-play"; Filename: "{app}\BBM-play.exe"; AppUserModelID: "xskysharma.BBMplay"
Name: "{autodesktop}\BBM-play"; Filename: "{app}\BBM-play.exe"; AppUserModelID: "xskysharma.BBMplay"; Tasks: desktopicon

[Run]
Filename: "{app}\BBM-play.exe"; Description: "Open BBM-play"; Flags: nowait postinstall skipifsilent
; an update from inside the app opens it again
Filename: "{app}\BBM-play.exe"; Flags: nowait; Check: Relaunch

[Code]
function Relaunch: Boolean;
begin
  Result := ExpandConstant('{param:RELAUNCH|0}') = '1';
end;
