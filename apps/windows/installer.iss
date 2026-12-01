[Setup]
AppId=az.cloak
AppName=AZ Cloak
AppVersion=0.8.0
DefaultDirName={localappdata}\Programs\AZ Cloak
DefaultGroupName=AZ Cloak
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
OutputBaseFilename=AZ-Cloak-0.8.0-Setup
OutputDir=..\..\artifacts
Compression=lzma2

[Files]
Source: "..\..\artifacts\portable\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs

[Icons]
Name: "{group}\AZ Cloak"; Filename: "{app}\AzCloak.exe"
