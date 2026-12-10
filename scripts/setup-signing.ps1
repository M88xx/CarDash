param(
    [string]$Repo = "M88xx/CarDash",
    [string]$Branch = "arena/cb7fb2c0-cardash",
    [string]$WorkDir = (Join-Path $env:USERPROFILE "CarDashSigning")
)

$ErrorActionPreference = "Stop"
$script:GhPath = $null

function Find-Keytool {
    $command = Get-Command keytool -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }

    $candidates = @()
    if ($env:ProgramFiles) {
        $candidates += Join-Path $env:ProgramFiles "Android\Android Studio\jbr\bin\keytool.exe"
    }
    if ($env:LOCALAPPDATA) {
        $candidates += Join-Path $env:LOCALAPPDATA "Programs\Android Studio\jbr\bin\keytool.exe"
    }
    if (${env:ProgramFiles(x86)}) {
        $candidates += Join-Path ${env:ProgramFiles(x86)} "Android\Android Studio\jbr\bin\keytool.exe"
    }
    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path $candidate)) { return $candidate }
    }
    throw "keytool was not found. Install Android Studio or JDK 17, then run this script again."
}

function New-StrongPassword {
    $bytes = New-Object byte[] 32
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return [System.BitConverter]::ToString($bytes).Replace("-", "")
}

function Set-GhSecret {
    param(
        [Parameter(Mandatory = $true)][string]$Name,
        [Parameter(Mandatory = $true)][string]$Value
    )

    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $script:GhPath
    $startInfo.Arguments = "secret set $Name --repo $script:Repo"
    $startInfo.UseShellExecute = $false
    $startInfo.CreateNoWindow = $true
    $startInfo.RedirectStandardInput = $true
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true

    $process = [System.Diagnostics.Process]::Start($startInfo)
    $process.StandardInput.Write($Value)
    $process.StandardInput.Close()
    $stdout = $process.StandardOutput.ReadToEnd()
    $stderr = $process.StandardError.ReadToEnd()
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) {
        throw "GitHub CLI failed for ${Name}: $stderr $stdout"
    }
}

New-Item -ItemType Directory -Force -Path $WorkDir | Out-Null
$keystore = Join-Path $WorkDir "release.p12"
$passwordFile = Join-Path $WorkDir "signing-password.txt"

if ((Test-Path $keystore) -ne (Test-Path $passwordFile)) {
    throw "Signing files are incomplete in $WorkDir. Restore both release.p12 and signing-password.txt before continuing."
}

if (-not (Test-Path $keystore)) {
    $keytool = Find-Keytool
    $password = New-StrongPassword
    [System.IO.File]::WriteAllText(
        $passwordFile,
        $password,
        (New-Object System.Text.UTF8Encoding($false))
    )

    $keytoolArgs = @(
        "-genkeypair",
        "-v",
        "-keystore", $keystore,
        "-storetype", "PKCS12",
        "-alias", "cardash",
        "-keyalg", "RSA",
        "-keysize", "2048",
        "-validity", "10000",
        "-dname", "CN=CarDash, OU=CarDash, O=CarDash, L=Dammam, ST=Eastern Province, C=SA",
        "-storepass:file", $passwordFile,
        "-keypass:file", $passwordFile
    )
    & $keytool @keytoolArgs
    if ($LASTEXITCODE -ne 0) { throw "keytool failed to create the signing key." }
    Write-Host "Created a new signing key and a strong random password."
} else {
    $password = [System.IO.File]::ReadAllText($passwordFile).Trim()
    Write-Host "Using the existing signing key in $WorkDir."
}

$base64Key = [Convert]::ToBase64String([System.IO.File]::ReadAllBytes($keystore))

$ghCommand = Get-Command gh -ErrorAction SilentlyContinue
$ghReady = $false
if ($ghCommand) {
    $script:GhPath = $ghCommand.Source
    & $script:GhPath auth status | Out-Null
    $ghReady = $LASTEXITCODE -eq 0
}

if ($ghReady) {
    try {
        Set-GhSecret -Name "SIGNING_KEY_BASE64" -Value $base64Key
        Set-GhSecret -Name "SIGNING_PASSWORD" -Value $password
        Write-Host "GitHub Secrets were added or updated successfully."
    } catch {
        Write-Warning "Automatic secret setup failed: $($_.Exception.Message)"
        $ghReady = $false
    }
}

if (-not $ghReady) {
    $secretsUrl = "https://github.com/$Repo/settings/secrets/actions"
    Write-Host ""
    Write-Host "Opening GitHub Secrets. Complete these two steps:"
    Write-Host "1. Create SIGNING_KEY_BASE64 and paste the clipboard value."
    Set-Clipboard -Value $base64Key
    Start-Process $secretsUrl
    Read-Host "Press Enter after adding SIGNING_KEY_BASE64"

    Write-Host "2. Create SIGNING_PASSWORD and paste the clipboard value."
    Set-Clipboard -Value $password
    Read-Host "Press Enter after adding SIGNING_PASSWORD"
}

Write-Host ""
Write-Host "Keep these two files private and back them up securely:"
Write-Host "  $keystore"
Write-Host "  $passwordFile"
Write-Host "Do not upload them to GitHub or send them in chat."

if ($ghReady) {
    & $script:GhPath workflow run build.yml --repo $Repo --ref $Branch
    if ($LASTEXITCODE -eq 0) {
        Write-Host "Official release workflow started."
    } else {
        Write-Warning "Could not start the workflow automatically. Run Build APK manually from GitHub Actions."
    }
} else {
    Write-Host "Now open Actions -> Build APK -> Run workflow and select branch $Branch."
    Start-Process "https://github.com/$Repo/actions/workflows/build.yml"
}

Write-Host "Setup finished."
