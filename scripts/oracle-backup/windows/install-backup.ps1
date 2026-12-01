<#
.SYNOPSIS
  Installs the CampusFlow Oracle backup on this Windows computer for the current user (no admin rights).
  Creates the config, a random encryption key (only if absent), private folders, and the scheduled task.
.NOTES
  Re-running is safe: an existing encryption-key is never replaced.
#>
param(
    [string]$RemoteHost = '92.5.84.114',
    [string]$RemoteUser = 'ubuntu',
    [string]$SshKey = (Join-Path $env:USERPROFILE '.ssh\oracle.key'),
    [string]$DatabaseContainer = 'campusflow-oracle-postgresql-1',
    [string]$AttachmentsVolume = 'campusflow-oracle_attachments',
    [int]$Retention = 30,
    [string]$TaskTime = '02:30',
    [string]$TaskName = 'CampusFlow Oracle Backup'
)
$ErrorActionPreference = 'Stop'
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
$cfg = Join-Path $env:USERPROFILE '.config\campusflow-backup'
$data = Join-Path $env:USERPROFILE '.local\share\campusflow-backup\oracle-v1'
$lib = Join-Path $env:USERPROFILE '.local\lib\campusflow-backup'
$user = "$env:USERDOMAIN\$env:USERNAME"

function Set-Private($path) {
    # drop inherited access, keep full control for the current user only
    icacls $path /inheritance:r /grant:r "${user}:(OI)(CI)F" | Out-Null
    if ($LASTEXITCODE) { throw "icacls failed for $path" }
}
function Set-PrivateFile($path) {
    icacls $path /inheritance:r /grant:r "${user}:F" | Out-Null
    if ($LASTEXITCODE) { throw "icacls failed for $path" }
}

foreach ($dir in @($cfg, $data, $lib, (Join-Path $cfg 'gnupg'), (Join-Path $cfg 'logs'))) {
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
}
Set-Private $cfg
Set-Private $data

$python = (Get-Command python.exe -ErrorAction Stop).Source
$gpg = 'C:\Program Files\GnuPG\bin\gpg.exe'
if (-not (Test-Path $gpg)) { throw 'Gpg4win/GnuPG not found at C:\Program Files\GnuPG\bin; install it first' }
$ssh = 'C:\Windows\System32\OpenSSH\ssh.exe'
if (-not (Test-Path $ssh)) { throw 'Windows OpenSSH client not found' }
if (-not (Test-Path $SshKey)) { throw "SSH key not found: $SshKey" }

# encryption key: generated once, never overwritten
$keyFile = Join-Path $cfg 'encryption-key'
if (-not (Test-Path $keyFile)) {
    $bytes = New-Object byte[] 48
    [System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
    [System.IO.File]::WriteAllText($keyFile, [Convert]::ToBase64String($bytes) + "`n")
    Write-Host 'Generated a new encryption-key. SAVE A COPY OF IT SEPARATELY (not in Git, not in chat).'
}
Set-PrivateFile $keyFile

# pinned host key
$hosts = Join-Path $cfg 'known_hosts'
$entries = & 'C:\Windows\System32\OpenSSH\ssh-keygen.exe' -F $RemoteHost | Where-Object { $_ -and -not $_.StartsWith('#') }
if (-not $entries) { throw "Host key for $RemoteHost is not in ~/.ssh/known_hosts; connect once with ssh and verify it" }
[System.IO.File]::WriteAllText($hosts, ($entries -join "`n") + "`n")
Set-PrivateFile $hosts

$config = [ordered]@{
    backup_dir = $data; ssh_key = $SshKey; known_hosts = $hosts; encryption_key = $keyFile
    gpg_home = (Join-Path $cfg 'gnupg'); gpg_path = $gpg; ssh_path = $ssh
    remote_host = $RemoteHost; remote_user = $RemoteUser
    database_container = $DatabaseContainer; attachments_volume = $AttachmentsVolume
    retention_count = $Retention
}
$configFile = Join-Path $cfg 'config.json'
[System.IO.File]::WriteAllText($configFile, ($config | ConvertTo-Json) + "`n")
Set-PrivateFile $configFile

Copy-Item -Force (Join-Path $here '..\backup.py') (Join-Path $lib 'backup.py')
Copy-Item -Force (Join-Path $here 'run-backup.ps1') (Join-Path $lib 'run-backup.ps1')

$wrapper = Join-Path $lib 'run-backup.ps1'
$action = New-ScheduledTaskAction -Execute 'powershell.exe' -Argument (
    "-NoProfile -NonInteractive -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$wrapper`" -Python `"$python`"")
$trigger = New-ScheduledTaskTrigger -Daily -At $TaskTime
$settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -RunOnlyIfNetworkAvailable `
    -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -MultipleInstances IgnoreNew `
    -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 10) -ExecutionTimeLimit (New-TimeSpan -Hours 2)
# Interactive logon: runs only while this user is signed in, needs no stored password and no admin rights.
$principal = New-ScheduledTaskPrincipal -UserId $user -LogonType Interactive -RunLevel Limited
Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger $trigger -Settings $settings `
    -Principal $principal -Description 'Daily encrypted backup of the CampusFlow Oracle VM (see scripts/oracle-backup/README.md)' -Force | Out-Null
Write-Host "Installed. Backups: $data ; config: $cfg ; task: '$TaskName' daily at $TaskTime."
