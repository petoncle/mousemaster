# Builds the Qt libraries of mousemaster in $buildDirectory\libraries, from sources that it downloads.
# QtJambi6.dll is Qt and QtJambi with only the parts that mousemaster uses, and the other libraries
# only have the names that QtJambi loads.
# src/main/qt/classes.txt has the classes that Java can call: a call to another class throws an
# UnsatisfiedLinkError. src/main/qt/types.txt has the types that QtJambi only converts.
param([Parameter(Mandatory)] [string] $buildDirectory)
$ErrorActionPreference = 'Stop'
$shared = "$PSScriptRoot\..\..\src\main\qt"
# The macOS plugin of Qt needs the first two.
$disabledFeatures = @('desktopservices', 'draganddrop') + (Get-Content "$shared\disabled-features.txt")
# The packages of an installed Qt 6.8.2, which QtJambi's generator needs.
$packagesUrl = 'https://download.qt.io/online/qtsdkrepository/windows_x86/desktop/qt6_682/qt6_682/' +
        'qt.qt6.682.win64_msvc2022_64/6.8.2-0-202501260838'
$packageSha256s = @{
    qtbase = '8cacc4e1b7567f12183df46bf1e7b3d7a7ce467e1266db3d93799d0e75acfd87'
    qtdeclarative = '8d36cea06437785bdfc622bf7c7688a9a6433c424c8e37a67a0bff9c420176c5' }
$qtSource = "$buildDirectory\qtbase"
$installedQt = "$buildDirectory\installed-qt"
$qt = "$buildDirectory\qt"
$generator = "$buildDirectory\generator"
$generated = "$buildDirectory\generated"
$objects = "$buildDirectory\objects"
$native = "$buildDirectory\qtjambi\src\cpp"
$libraries = "$buildDirectory\libraries"
$visualStudio = & "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe" -latest -products * `
        -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
$cmake = "$visualStudio\Common7\IDE\CommonExtensions\Microsoft\CMake"
New-Item -ItemType Directory $installedQt, $qt, $generator, $generated, $objects, $libraries | Out-Null

function Invoke-Commands([string] $name, [string[]] $commands) {
    @("@call `"$visualStudio\VC\Auxiliary\Build\vcvars64.bat`" >nul 2>nul",
      "@set PATH=%PATH%;$installedQt\bin;$cmake\CMake\bin;$cmake\Ninja") +
            ($commands | ForEach-Object { "$_ || exit /b 1" }) |
            Set-Content "$buildDirectory\$name.cmd" -Encoding ascii
    cmd /c "$buildDirectory\$name.cmd"
    if ($LASTEXITCODE -ne 0) {
        throw "$name failed"
    }
}

Invoke-Commands 'sources' (@(Get-Content "$shared\repositories.txt" | ForEach-Object {
    $name, $url, $commit = $_ -split ' '
    "git init -q `"$buildDirectory\$name`""
    "cd /d `"$buildDirectory\$name`""
    "git fetch -q --depth 1 $url $commit"
    'git -c core.autocrlf=false -c core.longpaths=true checkout -q FETCH_HEAD'
}) + "cd /d `"$buildDirectory\qtjambi`"" +
        "git -c core.autocrlf=false apply `"$shared\qtjambi-generator.patch`"")
foreach ($package in $packageSha256s.Keys) {
    $archive = "$buildDirectory\$package.7z"
    $archiveUrl = "$packagesUrl$package-Windows-Windows_11_23H2-MSVC2022-Windows-Windows_11_23H2-X86_64.7z"
    Invoke-Commands "$package-download" "curl -sSfL -o `"$archive`" $archiveUrl"
    if ((Get-FileHash $archive -Algorithm SHA256).Hash -ne $packageSha256s[$package]) {
        throw "$archiveUrl has another SHA-256"
    }
    Invoke-Commands "$package-extraction" "cd /d `"$installedQt`"", "cmake -E tar xf `"$archive`""
}
$features = $disabledFeatures | ForEach-Object { "-DQT_FEATURE_$_=OFF" }
Invoke-Commands 'qt' "cd /d `"$qt`"", 'set CC=cl', 'set CXX=cl',
        "call `"$qtSource\configure.bat`" -release -static -static-runtime -opensource -confirm-license -nomake examples -nomake tests -no-opengl -no-dbus -no-icu -no-openssl -qt-zlib -qt-harfbuzz -qt-pcre -no-widgets -no-pch -- -DCMAKE_C_FLAGS=/volatileMetadata- -DCMAKE_CXX_FLAGS=/volatileMetadata- $features",
        'cmake --build . --target Core Gui QWindowsIntegrationPlugin'
$generatorBuilds = foreach ($project in 'library', 'executable') {
    "qmake -o Makefile.$project `"$native\QtJambiGenerator\$project.pro`" QTJAMBI_PATCH_VERSION=2"
    "nmake /nologo /f Makefile.$project release"
}
Invoke-Commands 'generator' (@("cd /d `"$generator`"", 'set CL=/MP') + $generatorBuilds +
        "cd /d `"$buildDirectory\bin`"" +
        ".\QtJambiGenerator.exe `"--import-directories=$native\QtJambiGenerator`" `"--output-directory=$generated`" `"--include-directories=$qt\include;$native\QtJambiGenerator\targets;$native;$env:JAVA_HOME\include;$env:JAVA_HOME\include\win32`" -DQTJAMBI_GENERATOR_RUNNING")

# A header of QtJambi only compiles in Visual Studio 2026 after the headers of QBitArray and MSG.
$commonFlags = '/nologo /c /MP /MT /O2 /Gy /Gw /GR /EHsc /std:c++17 /permissive- /volatileMetadata-',
        '/Zc:__cplusplus /Zc:externConstexpr /Zc:inline /bigobj /W0 /utf-8 /DUNICODE /D_UNICODE',
        '/DNOMINMAX /DNDEBUG /DQT_NO_DEBUG /DQT_CORE_LIB /DQT_GUI_LIB /DQTJAMBI_PATCH_VERSION=2',
        '/DQT_DISABLE_DEPRECATED_UP_TO=0x050000 /FIQtCore/QBitArray /FIQtCore/qt_windows.h'
$includes = "$qtSource\mkspecs\win32-msvc", "$qt\include", "$qt\include\QtCore",
        "$qt\include\QtGui", "$qt\include\QtCore\6.8.2", "$qt\include\QtCore\6.8.2\QtCore",
        "$qt\include\QtGui\6.8.2", "$qt\include\QtGui\6.8.2\QtGui", "$generated\cpp",
        "$generated\cpp\QtJambiCore", "$generated\cpp\QtJambiGui", $native,
        "$env:JAVA_HOME\include", "$env:JAVA_HOME\include\win32"

function New-Compilation([string] $name, [string] $module, [string] $header, $sources, $flags) {
    New-Item -ItemType Directory -Force "$objects\$name" | Out-Null
    $commonFlags + $flags + ($includes + "$native\$module" | ForEach-Object { "/I`"$_`"" }) +
            "/FI`"$native\$module\$header`"" + "/Fo`"$($objects.Replace('\', '/'))/$name/`"" +
            ($sources | ForEach-Object { "`"$_`"" }) |
            Set-Content "$objects\$name.rsp" -Encoding ascii
    "cl `"@$objects\$name.rsp`""
}

$qtJambiSources = Get-ChildItem "$native\QtJambi\*.cpp" -Exclude 'containeraccess_linkedlist.cpp',
        'containeraccess_vector.cpp', 'variant.cpp' | ForEach-Object FullName
$moduleSources = @{
    Core = Get-ChildItem "$native\QtJambiCore\*.cpp" -Exclude 'QLinkedList_shell.cpp',
            'QVector_shell.cpp' | ForEach-Object FullName
    Gui = @("$native\QtJambiGui\impl.cpp")
}
$compilations = @(New-Compilation 'QtJambi' 'QtJambi' 'qtjambi_pch.h' $qtJambiSources)
foreach ($module in 'Core', 'Gui') {
    $classSources, $typeSources = 'classes.txt', 'types.txt' | ForEach-Object {
        , @(Get-Content "$shared\$_" | Where-Object { $_ -like "QtJambi$module/*" } |
                ForEach-Object { "$generated\cpp\$($_.Replace('/', '\'))_shell.cpp" })
    }
    # The start of a module registers all of its types: only the compiled ones here.
    $compiled = $qtJambiSources + $moduleSources[$module] + $classSources + $typeSources |
            Get-Item | Select-String '^void (initialize_meta_info_\w+)\(\)\s*\{' |
            ForEach-Object { $_.Matches[0].Groups[1].Value }
    $metaInfo = Get-Content "$generated\cpp\QtJambi$module\metainfo.cpp" | Where-Object {
        $_ -notmatch '^\s*(void )?(initialize_meta_info_\w+)\(\);' -or $compiled -contains $Matches[2]
    }
    $metaInfo -replace 'JNI_ONLOAD\(', "JNI_OnLoad_QtJambi$module(" |
            Set-Content "$objects\metainfo.$module.cpp" -Encoding ascii
    $compilations += New-Compilation $module "QtJambi$module" 'pch_p.h' `
            ($moduleSources[$module] + $classSources + "$objects\metainfo.$module.cpp")
    $compilations += New-Compilation "$module.types" "QtJambi$module" 'pch_p.h' $typeSources '/DJNIEXPORT='
}
'#include <QtPlugin>', 'Q_IMPORT_PLUGIN(QWindowsIntegrationPlugin)' |
        Set-Content "$objects\plugin.cpp" -Encoding ascii
$compilations += New-Compilation 'plugin' 'QtJambi' 'qtjambi_pch.h' "$objects\plugin.cpp"
$systemLibraries = 'advapi32 authz comdlg32 d2d1 d3d11 d3d12 d3d9 dwmapi dwrite dxgi dxguid gdi32',
        'imm32 kernel32 netapi32 ole32 oleaut32 runtimeobject setupapi shcore shell32',
        'shlwapi synchronization uiautomationcore user32 userenv uuid uxtheme version',
        'winmm winspool ws2_32 wtsapi32' -split ' ' |
        ForEach-Object { "$_.lib" }
# QtJambi and QtJambiCore both define a few classes, the same way.
'/NOLOGO /DLL /OPT:REF,ICF /INCREMENTAL:NO /FORCE:MULTIPLE /IGNORE:4006,4088,4217',
        "/OUT:`"$libraries\QtJambi6.dll`" /IMPLIB:`"$objects\QtJambi6.lib`"",
        ('QtJambi', 'Core', 'Core.types', 'Gui', 'Gui.types', 'plugin' |
                ForEach-Object { "`"$objects\$_\*.obj`"" }),
        "`"$qt\plugins\platforms\qwindows.lib`"",
        ('Qt6Gui', 'Qt6Core', 'Qt6BundledHarfbuzz', 'Qt6BundledLibpng', 'Qt6BundledPcre2',
                'Qt6BundledZLIB' | ForEach-Object { "`"$qt\lib\$_.lib`"" }),
        $systemLibraries | ForEach-Object { $_ } | Set-Content "$objects\link.rsp" -Encoding ascii
$names = @{ Qt6Core = ''; Qt6Gui = ''
            QtJambiCore6 = 'JNI_OnLoad=QtJambi6.JNI_OnLoad_QtJambiCore'
            QtJambiGui6 = 'JNI_OnLoad=QtJambi6.JNI_OnLoad_QtJambiGui' }
$nameLinks = foreach ($name in $names.Keys) {
    'EXPORTS', $names[$name] | Set-Content "$objects\$name.def" -Encoding ascii
    "link /NOLOGO /DLL /NOENTRY /MACHINE:X64 `"/DEF:$objects\$name.def`" `"/OUT:$libraries\$name.dll`" `"/IMPLIB:$objects\$name.lib`" `"$objects\QtJambi6.lib`""
}
Invoke-Commands 'libraries' (@($compilations) + "link `"@$objects\link.rsp`"" + $nameLinks)
