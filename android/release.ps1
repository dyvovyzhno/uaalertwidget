# Builds the prod release APK, signs it with the release key and publishes it as a GitHub release
# in the repository set by uaaw.updateRepo (gradle.properties). Phones running the app pick it up.
#
#   .\release.ps1 -Notes "What changed"        # build and publish
#   .\release.ps1 -Notes "..." -DryRun         # build only, show what would be published
#
# Needs: JAVA_HOME and ANDROID_HOME set, gh logged in, the signing key in ~/.uaalertwidget-signing/.
param(
    [Parameter(Mandatory = $true)][string]$Notes,
    [switch]$DryRun
)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$gradle = Get-Content app\build.gradle -Raw
$code = [regex]::Match($gradle, 'versionCode\s+(\d+)').Groups[1].Value
$name = [regex]::Match($gradle, "versionName\s+'([^']+)'").Groups[1].Value
$repo = (Select-String -Path gradle.properties -Pattern '^uaaw\.updateRepo=(.+)$').Matches[0].Groups[1].Value.Trim()
if (-not (Test-Path "$HOME\.uaalertwidget-signing\keystore.properties")) { throw "Release signing key not found in $HOME\.uaalertwidget-signing" }

.\gradlew.bat assembleProdRelease --console=plain -q
if ($LASTEXITCODE -ne 0) { throw "Build failed" }

$apk = "app\build\outputs\apk\prod\release\app-prod-release.apk"
if (-not (Test-Path $apk)) { throw "Signed APK not found: $apk" }
New-Item -ItemType Directory -Force ..\dist | Out-Null
$out = "..\dist\UAAlertsWidget-$name-$code.apk"
Copy-Item $apk $out -Force
Write-Host "Built $out (version $name, code $code)"

if ($DryRun) { Write-Host "Dry run: would publish v$name to $repo"; exit 0 }
gh release create "v$name" $out --repo $repo --title "UA Alerts Widget $name" --notes $Notes
if ($LASTEXITCODE -ne 0) { throw "Publishing failed" }
Write-Host "Published v$name to https://github.com/$repo/releases"
