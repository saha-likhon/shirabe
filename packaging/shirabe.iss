; ISCC /DVersion=1.0.6 /DApp=folder /DCpu=x64|arm64 /DName=file-name /O<out> Shirabe.iss
[Setup]
AppId={{B5E0B6E4-7C1D-4F43-9A35-5D0C6E1B91A7}
AppName=Shirabe
AppVersion={#Version}
AppVerName=Shirabe {#Version}
AppPublisher=Rakesh Saha Likhon
AppPublisherURL=https://getshirabe.asf.run
VersionInfoVersion={#Version}
DefaultDirName={autopf}\Shirabe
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
UninstallDisplayIcon={app}\Shirabe.exe
UninstallDisplayName=Shirabe
SetupIconFile=..\desktop\icons\1-wave.ico
WizardStyle=modern
Compression=lzma2/ultra64
SolidCompression=yes
CloseApplications=force
OutputBaseFilename={#Name}
LicenseFile=..\LICENSE

[Tasks]
Name: desktopicon; Description: "Put Shirabe on the desktop"

[InstallDelete]
; libraries of an older version must not stay beside the new ones
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "{#App}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs

[Icons]
Name: "{autoprograms}\Shirabe"; Filename: "{app}\Shirabe.exe"; AppUserModelID: "com.sahalikhon.shirabe"
Name: "{autodesktop}\Shirabe"; Filename: "{app}\Shirabe.exe"; AppUserModelID: "com.sahalikhon.shirabe"; Tasks: desktopicon

[Run]
Filename: "{app}\Shirabe.exe"; Description: "Open Shirabe"; Flags: nowait postinstall skipifsilent
; an update from inside the app opens it again
Filename: "{app}\Shirabe.exe"; Flags: nowait; Check: Relaunch

[UninstallDelete]
Type: files; Name: "{app}\crash-*.txt"

[UninstallRun]
; the app may still be playing in the tray
Filename: "{sys}\taskkill.exe"; Parameters: "/f /im Shirabe.exe"; Flags: runhidden; RunOnceId: "CloseApp"

[Code]
function Relaunch: Boolean;
begin
  Result := ExpandConstant('{param:RELAUNCH|0}') = '1';
end;
