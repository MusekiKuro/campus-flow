<#
.SYNOPSIS
  Scheduled entry point: runs one CampusFlow backup (or a check) and appends the outcome to a log.
.PARAMETER Action
  run (default) or check. With check, pass -BackupPath to a cfbackup-* folder.
#>
param(
    [string]$Python = 'python.exe',
    [string]$Script = (Join-Path $env:USERPROFILE '.local\lib\campusflow-backup\backup.py'),
    [string]$Config = (Join-Path $env:USERPROFILE '.config\campusflow-backup\config.json'),
    [ValidateSet('run', 'check')][string]$Action = 'run',
    [string]$BackupPath
)
$ErrorActionPreference = 'Stop'
$logDir = Join-Path $env:USERPROFILE '.config\campusflow-backup\logs'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null
$log = Join-Path $logDir 'backup.log'
# keep the log small: rotate at 1 MiB
if ((Test-Path $log) -and (Get-Item $log).Length -gt 1MB) { Move-Item -Force $log "$log.old" }
function Write-Log($text) { Add-Content -Path $log -Value ("{0:yyyy-MM-dd HH:mm:ss} {1}" -f (Get-Date), $text) }
$arguments = @('-I', $Script, '--config', $Config, $Action)
if ($Action -eq 'check') { $arguments += $BackupPath }
Write-Log "start $Action"
$ErrorActionPreference = 'Continue'   # native stderr must not abort the script (Windows PowerShell 5.1)
$output = & $Python @arguments 2>&1 | ForEach-Object { "$_" } | Out-String
$code = $LASTEXITCODE
Write-Log ("exit {0}: {1}" -f $code, $output.Trim())
exit $code
