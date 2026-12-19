# Builds the prod release APK, signs it with the release key and publishes it as a GitHub release
# in the repository set by uaaw.updateRepo (gradle.properties). Phones running the app pick it up.
#
#   .\release.ps1 -Notes "What changed"        # test, build, publish, tag the source
#   .\release.ps1 -Notes "..." -DryRun         # test and build only, show what would be published
#
# Before a release: raise versionCode and versionName in app/build.gradle and commit.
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
$tag = "v$name"
if (-not (Test-Path "$HOME\.uaalertwidget-signing\keystore.properties")) { throw "Release signing key not found in $HOME\.uaalertwidget-signing" }
if (-not (Test-Path "$PSScriptRoot\app\google-services.json")) { throw "app\google-services.json missing: the release would have no push notifications (see README, Push server)" }

if (-not $DryRun) {
    # A release must match a commit, and each version goes out once.
    if (git status --porcelain) { throw "Uncommitted changes: commit them first, so the release matches the code" }
    if (git tag --list $tag) { throw "Tag $tag already exists: raise versionName and versionCode in app/build.gradle" }
    gh release view $tag --repo $repo 2>$null | Out-Null
    if ($LASTEXITCODE -eq 0) { throw "Release $tag already exists in $repo" }
}

.\gradlew.bat testProdReleaseUnitTest assembleProdRelease --console=plain -q
if ($LASTEXITCODE -ne 0) { throw "Tests or build failed" }

$apk = "app\build\outputs\apk\prod\release\app-prod-release.apk"
if (-not (Test-Path $apk)) { throw "Signed APK not found: $apk" }
New-Item -ItemType Directory -Force ..\dist | Out-Null
$out = "..\dist\UAAlertsWidget-$name-$code.apk"
Copy-Item $apk $out -Force
Write-Host "Built $out (version $name, code $code)"

if ($DryRun) { Write-Host "Dry run: would publish $tag to $repo"; exit 0 }
# Tag the source first: when the releases live in this same repository, the release then uses this tag.
git tag -a $tag -m "UA Alerts Widget $name"
git push origin $tag
if ($LASTEXITCODE -ne 0) { throw "Pushing tag $tag failed" }
gh release create $tag $out --repo $repo --title "UA Alerts Widget $name" --notes $Notes
if ($LASTEXITCODE -ne 0) { throw "Publishing failed (tag $tag is already pushed; delete it or raise the version before retrying)" }
Write-Host "Published $tag to https://github.com/$repo/releases"
