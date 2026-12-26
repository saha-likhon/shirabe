# Starts the app in a folder and checks that it opens a window, draws, and stays open.
# Usage: try.ps1 <folder with BBM-play.exe> [picture.jpg]
param([string]$Folder, [string]$Picture)
$ErrorActionPreference = 'Stop'
$env:BBMPLAY_TRY = '1'
# A library with one resting song, so that there is something to show.
$home2 = Join-Path $env:APPDATA 'BBM-play'; New-Item -ItemType Directory -Force $home2 | Out-Null
$art = 'file:///' + ((Resolve-Path (Join-Path $PSScriptRoot '..\desktop\icons\256.png')).Path -replace '\\', '/')
[IO.File]::WriteAllText((Join-Path $home2 'library.json'), (@{ queue = @(@{ id = 'C:\none.wav'; title = 'Try'; artists = @(@{ name = 'BBM-play' }); art = $art; seconds = 60; source = 'File' }); queueIndex = 0; settings = @{ welcomed = $true; findCovers = $false } } | ConvertTo-Json -Depth 6))
$exe = Join-Path (Resolve-Path $Folder) 'BBM-play.exe'
Add-Type -AssemblyName System.Drawing, System.Windows.Forms
Add-Type @'
using System; using System.Runtime.InteropServices;
public static class Win {
  [StructLayout(LayoutKind.Sequential)] public struct Rect { public int L, T, R, B; }
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out Rect r);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
}
'@
[void][Win]::SetProcessDPIAware()
$out = Join-Path $env:RUNNER_TEMP 'try.log'
$app = Start-Process $exe -PassThru
$count = 0
foreach ($i in 1..60) {
    Start-Sleep 1
    $app.Refresh(); $own = Get-Process BBM-play -ErrorAction Ignore | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1; if ($own) { $app = $own }
    if ($app.HasExited) { Get-Content $out -ErrorAction Ignore; throw "the app stopped with code $($app.ExitCode)" }
    if ($app.MainWindowHandle -eq 0) { continue }
    [void][Win]::SetForegroundWindow($app.MainWindowHandle)
    $r = New-Object Win+Rect
    [void][Win]::GetWindowRect($app.MainWindowHandle, [ref]$r)
    $w = $r.R - $r.L; $h = $r.B - $r.T
    if ($w -lt 200 -or $h -lt 200) { continue }
    $shot = New-Object Drawing.Bitmap $w, $h
    $g = [Drawing.Graphics]::FromImage($shot)
    $g.CopyFromScreen($r.L, $r.T, 0, 0, $shot.Size)
    $seen = New-Object 'Collections.Generic.HashSet[int]'
    for ($x = 0; $x -lt $w; $x += 3) { for ($y = 0; $y -lt $h; $y += 3) { [void]$seen.Add($shot.GetPixel($x, $y).ToArgb()) } }
    $count = $seen.Count
    if ($count -gt 200 -and $i -gt 12) { break }
}
"window: $w x $h, colours: $count"
if ($count -le 200) { Get-Content $out -ErrorAction Ignore; throw 'nothing was drawn' }
if ($Picture) { $shot.Save($Picture, [Drawing.Imaging.ImageFormat]::Jpeg) }
# Windows' own media panel must know the app: song, cover, buttons and time.
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$wait = ([WindowsRuntimeExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
function Await($op, $type) { $t = $wait.MakeGenericMethod($type).Invoke($null, @($op)); [void]$t.Wait(10000); $t.Result }
[void][Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]
$all = (Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])).GetSessions()
$mine = $all | Where-Object { $_.SourceAppUserModelId -match 'BBM' } | Select-Object -First 1
if (-not $mine) { Get-Content (Join-Path $env:APPDATA 'BBM-play\panel.txt') -ErrorAction Ignore; throw "the media panel does not know the app; it knows: $($all | ForEach-Object { $_.SourceAppUserModelId })" }
$song = Await ($mine.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
"media panel: $($song.Title) / $($song.Artist), cover: $($null -ne $song.Thumbnail), status $($mine.GetPlaybackInfo().PlaybackStatus), length $($mine.GetTimelineProperties().EndTime)"
if ($song.Title -ne 'Try' -or $null -eq $song.Thumbnail) { throw 'the media panel shows the wrong song' }
Get-Content $out -ErrorAction Ignore | Select-Object -First 60
$app.Refresh()
Get-Process BBM-play -ErrorAction Ignore | Stop-Process -Force
"works on $([Runtime.InteropServices.RuntimeInformation]::OSDescription) $([Runtime.InteropServices.RuntimeInformation]::OSArchitecture)"
