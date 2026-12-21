# Publishes a version. This script tags the commit; GitHub Actions (.github/workflows/release.yml) then builds
# and signs the prod APK from that tag, attests where it came from and publishes it as a GitHub release in the
# repository set by uaaw.updateRepo (gradle.properties). Phones running the app pick it up.
# On macOS or Linux, release.sh does the same.
#
#   .\release.ps1 -Notes "What changed"        # test, tag, push the tag, wait for the release
#   .\release.ps1 -Notes "..." -DryRun         # test and build here with the local key, publish nothing
#
# Before a release: raise versionCode and versionName in app/build.gradle, commit and push.
# Needs: JAVA_HOME and ANDROID_HOME set, gh logged in, and once the "release" environment on GitHub
# (release-secrets.ps1). -DryRun also needs the signing key in ~/.uaalertwidget-signing/ and app\google-services.json.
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

if ($DryRun) {
    if (-not (Test-Path "$HOME\.uaalertwidget-signing\keystore.properties")) { throw "Release signing key not found in $HOME\.uaalertwidget-signing" }
    if (-not (Test-Path "$PSScriptRoot\app\google-services.json")) { throw "app\google-services.json missing: the release would have no push notifications (see README, Push server)" }
    .\gradlew.bat testProdReleaseUnitTest assembleProdRelease --console=plain -q
    if ($LASTEXITCODE -ne 0) { throw "Tests or build failed" }
    $apk = "app\build\outputs\apk\prod\release\app-prod-release.apk"
    New-Item -ItemType Directory -Force ..\dist | Out-Null
    $out = "..\dist\UAAlertsWidget-$name-$code.apk"
    Copy-Item $apk $out -Force
    Write-Host "Built $out (version $name, code $code, commit $(git rev-parse HEAD))"
    Write-Host "SHA-256 $((Get-FileHash $out -Algorithm SHA256).Hash.ToLower())"
    Write-Host "Dry run: a real release is built by GitHub from tag $tag, so its APK and hash will differ"
    exit 0
}

# A release must match a commit that is on GitHub, and each version goes out once.
if (git status --porcelain) { throw "Uncommitted changes: commit them first, so the release matches the code" }
if (git tag --list $tag) { throw "Tag $tag already exists: raise versionName and versionCode in app/build.gradle" }
gh release view $tag --repo $repo 2>$null | Out-Null
if ($LASTEXITCODE -eq 0) { throw "Release $tag already exists in $repo" }
git fetch --quiet origin
if (-not (git branch -r --contains HEAD)) { throw "This commit is not on GitHub yet: push its branch first" }

# Quick check here, so a failing test does not cost a pushed tag.
.\gradlew.bat testProdReleaseUnitTest --console=plain -q
if ($LASTEXITCODE -ne 0) { throw "Tests failed" }

# The tag's message is the release title and notes; the workflow adds the commit, the APK's SHA-256 and the certificate.
$msg = Join-Path ([IO.Path]::GetTempPath()) "uaaw-tag-$tag.txt"
[IO.File]::WriteAllText($msg, "UA Alerts Widget $name`n`n$($Notes.Trim())`n", [Text.UTF8Encoding]::new($false))
git tag -a $tag -F $msg --cleanup=whitespace
$tagged = $LASTEXITCODE -eq 0
Remove-Item $msg
if (-not $tagged) { throw "Tagging failed" }
git push origin $tag
if ($LASTEXITCODE -ne 0) { throw "Pushing tag $tag failed" }
Write-Host "Pushed $tag. GitHub now builds, signs, attests and publishes it."

$run = $null
for ($i = 0; $i -lt 20 -and -not $run; $i++) {
    Start-Sleep -Seconds 3
    $run = gh run list --repo $repo --workflow release.yml --branch $tag --limit 1 --json databaseId --jq '.[0].databaseId'
}
if (-not $run) { Write-Host "Follow it at https://github.com/$repo/actions/workflows/release.yml"; exit 0 }
gh run watch $run --repo $repo --exit-status
if ($LASTEXITCODE -ne 0) {
    throw ("The release build failed: https://github.com/$repo/actions/runs/$run`n" +
        "If it was a passing problem, re-run the job there. Otherwise fix it, delete the tag " +
        "(git push origin :refs/tags/$tag; git tag -d $tag) and run this script again.")
}
Write-Host "Published https://github.com/$repo/releases/tag/$tag"
