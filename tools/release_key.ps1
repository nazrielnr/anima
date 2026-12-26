# Makes the key that releases are signed with and hands it to GitHub, so that .github/workflows/release.yml can sign. See docs/RELEASING.md.
# You type the password; it goes to keytool and to GitHub's secrets and is written nowhere else.
#
#   powershell -NoProfile -ExecutionPolicy Bypass -File tools\release_key.ps1
#
# Needs a JDK (keytool) and the GitHub CLI, logged in (gh auth login).
param([string]$Store = "$HOME\anima.jks")
$ErrorActionPreference = "Stop"

function Find-Keytool {
    $found = Get-Command keytool -ErrorAction SilentlyContinue
    if ($found) { return $found.Source }
    foreach ($place in "$env:JAVA_HOME\bin\keytool.exe", "$env:ProgramFiles\Android\Android Studio\jbr\bin\keytool.exe", "$env:ProgramFiles\Java\*\bin\keytool.exe", "$env:ProgramFiles\Eclipse Adoptium\*\bin\keytool.exe") {
        $hit = Get-Item $place -ErrorAction SilentlyContinue | Sort-Object FullName | Select-Object -Last 1
        if ($hit) { return $hit.FullName }
    }
    throw "No keytool found: install a JDK, or set JAVA_HOME."
}

$keytool = Find-Keytool
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw "The GitHub CLI (gh) is not installed." }
$origin = git -C $PSScriptRoot remote get-url origin
$repo = gh repo view $origin --json nameWithOwner -q .nameWithOwner
if ($LASTEXITCODE) { throw "gh cannot see the repository: gh auth login" }

$there = gh secret list -R $repo
if ($LASTEXITCODE) { throw "gh may not read the secrets of $repo." }
# Another key than before and no installed Anima could ever be updated again.
if (($there -match "^KEYSTORE_BASE64\b") -and -not (Test-Path $Store)) {
    throw "$repo already has a key, and $Store is not here. Fetch your copy of the key to $Store; a new one must not replace it."
}

$new = -not (Test-Path $Store)
$said = if ($new) { "A password for the new key (6 characters or more, letters and digits)" } else { "The password of $Store" }
$password = (New-Object System.Net.NetworkCredential("", (Read-Host $said -AsSecureString))).Password
if ($new) {
    $again = (New-Object System.Net.NetworkCredential("", (Read-Host "Once more" -AsSecureString))).Password
    if ($password -cne $again) { throw "The two are not the same." }
}
if ($password.Length -lt 6 -or $password -match "[^ -~]") { throw "6 characters or more, and only plain ones." }

try {
    $env:ANIMA_STOREPASS = $password
    if ($new) {
        & $keytool -genkeypair -keystore $Store -storetype PKCS12 -alias anima -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=Anima" -storepass:env ANIMA_STOREPASS
        if ($LASTEXITCODE) { throw "keytool could not make the key." }
    }
    & $keytool -list -keystore $Store -alias anima -storepass:env ANIMA_STOREPASS | Out-Null
    if ($LASTEXITCODE) { throw "That is not the password of $Store, or it holds no key named anima." }

    $OutputEncoding = New-Object System.Text.UTF8Encoding($false) # what is piped to gh arrives as it is
    [Convert]::ToBase64String([IO.File]::ReadAllBytes($Store)) | gh secret set KEYSTORE_BASE64 -R $repo
    if ($LASTEXITCODE) { throw "KEYSTORE_BASE64 did not get to GitHub." }
    $password | gh secret set KEYSTORE_PASSWORD -R $repo
    if ($LASTEXITCODE) { throw "KEYSTORE_PASSWORD did not get to GitHub." }
    "anima" | gh secret set KEY_ALIAS -R $repo
    if ($LASTEXITCODE) { throw "KEY_ALIAS did not get to GitHub." }
} finally {
    Remove-Item Env:ANIMA_STOREPASS -ErrorAction SilentlyContinue
}
Write-Host ""
Write-Host "Done: $repo can sign releases now."
Write-Host "Keep a copy of $Store and its password somewhere safe: without them an installed Anima cannot be updated."
