# Opens a Linux desktop in the browser, to test by hand: open.ps1 <desktop>
# The user and the password are both "tester". What you change is gone after
# open.ps1 <desktop> -Stop.
param(
    [Parameter(Mandatory)]
    [ValidateSet('sway', 'kde', 'gnome', 'x11', 'hyprland', 'labwc', 'river', 'wayfire', 'niri',
        'cosmic', 'scroll', 'swayfx', 'mango', 'umbriel', 'budgie')]
    [string] $Desktop,
    [switch] $Stop
)
$directory = $PSScriptRoot.Substring(0, 1).ToLower() + $PSScriptRoot.Substring(2).Replace('\', '/')
$command = if ($Stop) { 'stop' } else { 'view' }
$output = wsl.exe -d mousemaster-linux -u root -- bash "/mnt/$directory/vm.sh" $command $Desktop
if ($LASTEXITCODE -ne 0) { Write-Error "$output"; exit 1 }
if (-not $Stop) {
    $output
    Start-Process ($output | Select-Object -Last 1)
}
