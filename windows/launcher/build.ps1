# Builds mousemaster.exe: launcher.c with the native image mousemaster.dll, its libraries and the
# OCR models as its payload. cl.exe and rc.exe are the ones native-image needs.
param([Parameter(Mandatory)] [string] $targetDirectory,
      [Parameter(Mandatory)] [string] $imageName,
      [Parameter(Mandatory)] [string] $xzJar)
$ErrorActionPreference = 'Stop'
$launcherDirectory = New-Item -ItemType Directory -Force "$targetDirectory\launcher"
& "$env:JAVA_HOME\bin\java" -Xmx4g -cp $xzJar "$PSScriptRoot\Packer.java" $targetDirectory $imageName `
        "$PSScriptRoot\..\vcruntime" "$launcherDirectory\payload.bin"
if ($LASTEXITCODE -ne 0) {
    throw "The payload is not packed"
}
'PAYLOAD RCDATA "payload.bin"' | Set-Content "$launcherDirectory\payload.rc" -Encoding ascii
$visualStudio = & "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe" -latest -products * `
        -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
@"
@call "$visualStudio\VC\Auxiliary\Build\vcvars64.bat" >nul 2>nul
@cd /d "$launcherDirectory"
rc /nologo payload.rc || exit /b 1
cl /nologo /O2 /MT /W3 /WX "$PSScriptRoot\launcher.c" payload.res "$targetDirectory\mousemaster.res" /Fe:"$targetDirectory\$imageName.exe" /link /OPT:REF,ICF advapi32.lib || exit /b 1
"@ | Set-Content "$launcherDirectory\link.cmd" -Encoding ascii
cmd /c "$launcherDirectory\link.cmd"
if ($LASTEXITCODE -ne 0) {
    throw "The launcher does not compile"
}
