; Installer for one person, without administrator rights. Build it with Inno Setup 6, after publishing the app:
;   dotnet publish desktop -c Release -r win-x64 --self-contained -o blank
;   iscc /DVersion=0.3.2 desktop\installer.iss
#ifndef Version
  #error Pass the version, such as /DVersion=0.3.2
#endif

[Setup]
AppId={{7B1F0C52-6E0D-4B7E-9C39-5D2A8F4E1B60}
AppName=blank.
AppVersion={#Version}
AppVerName=blank. {#Version}
AppPublisher=blank.
AppPublisherURL=https://github.com/rck1996/Blank
VersionInfoVersion={#Version}
SourceDir=..
OutputDir=installer
OutputBaseFilename=blank-windows-setup
SetupIconFile=desktop\Resources\blank.ico
UninstallDisplayIcon={app}\Blank.Desktop.exe
PrivilegesRequired=lowest
DefaultDirName={localappdata}\Programs\blank
DisableDirPage=yes
DisableProgramGroupPage=yes
DisableReadyPage=yes
WizardStyle=modern
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
Compression=lzma2/max
SolidCompression=yes
CloseApplications=yes
RestartApplications=no

[Languages]
Name: es; MessagesFile: compiler:Languages\Spanish.isl

[Tasks]
Name: desktopicon; Description: {cm:CreateDesktopIcon}; Flags: unchecked

[InstallDelete]
; Parts of an older version that this one may not have.
Type: files; Name: {app}\*.dll

[Files]
Source: blank\*; DestDir: {app}; Flags: ignoreversion recursesubdirs

[Icons]
Name: {userprograms}\blank.; Filename: {app}\Blank.Desktop.exe
Name: {userdesktop}\blank.; Filename: {app}\Blank.Desktop.exe; Tasks: desktopicon

[Registry]
; The app writes these only if the person offers it as a browser in its settings (DefaultBrowser.cs). They leave with it.
Root: HKCU; Subkey: Software\Classes\BlankURL; Flags: dontcreatekey uninsdeletekey
Root: HKCU; Subkey: Software\Clients\StartMenuInternet\blank; Flags: dontcreatekey uninsdeletekey
Root: HKCU; Subkey: Software\RegisteredApplications; ValueType: none; ValueName: blank.; Flags: dontcreatekey uninsdeletevalue

[Run]
Filename: {app}\Blank.Desktop.exe; Description: {cm:LaunchProgram,blank.}; Flags: nowait postinstall skipifsilent
