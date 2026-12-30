# Copies the Qt libraries into src/main/resources-windows/qt/bin. They come from the cache directory,
# where build.ps1 builds them once for each content of the files that it reads: 15 minutes with 32
# threads.
$ErrorActionPreference = 'Stop'
$cacheDirectory = "$env:LOCALAPPDATA\mousemaster-qt"
$buildDirectory = "$cacheDirectory\build"
$text = Get-Content "$PSScriptRoot\build.ps1", "$PSScriptRoot\..\*.txt",
        "$PSScriptRoot\..\qtjambi-generator.patch"
$hash = [Security.Cryptography.SHA256]::Create().ComputeHash(
        [Text.Encoding]::UTF8.GetBytes($text -join "`n"))
$cachedLibraries = "$cacheDirectory\$([BitConverter]::ToString($hash, 0, 8).Replace('-', ''))"
# Another worktree can build them at the same time.
$mutex = New-Object Threading.Mutex $false, 'mousemaster-qt'
try {
    [void] $mutex.WaitOne()
}
catch [Threading.AbandonedMutexException] {
}
if (-not (Test-Path $cachedLibraries)) {
    if (Test-Path $buildDirectory) {
        Remove-Item -Recurse -Force $buildDirectory
    }
    New-Item -ItemType Directory $buildDirectory | Out-Null
    & "$PSScriptRoot\build.ps1" $buildDirectory
    Move-Item "$buildDirectory\libraries" $cachedLibraries
    Remove-Item -Recurse -Force $buildDirectory
}
$mutex.ReleaseMutex()
$binDirectory = New-Item -ItemType Directory -Force "$PSScriptRoot\..\..\resources-windows\qt\bin"
foreach ($library in Get-ChildItem $cachedLibraries) {
    $copy = "$binDirectory\$($library.Name)"
    if (-not (Test-Path $copy) -or (Get-FileHash $copy).Hash -ne (Get-FileHash $library.FullName).Hash) {
        Copy-Item $library.FullName $copy
        # Maven compresses it again only if it is newer than its compressed file.
        (Get-Item $copy).LastWriteTime = Get-Date
    }
}
