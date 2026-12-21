# One-time setup for .github/workflows/release.yml: gives GitHub what it needs to build and sign releases.
# Creates the environment "release" in the repository, which only version tags (v*) may use, and stores there:
#   RELEASE_KEYSTORE             the release key file (release.jks), base64
#   RELEASE_KEYSTORE_PROPERTIES  its passwords and alias: keystore.properties without the storeFile line
#   GOOGLE_SERVICES_JSON         app\google-services.json, the Firebase config for push
# Prints no secret. Run it again after changing any of them. Needs gh logged in as an admin of the repository.
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true
Set-Location $PSScriptRoot

$repo = (Select-String -Path gradle.properties -Pattern '^uaaw\.updateRepo=(.+)$').Matches[0].Groups[1].Value.Trim()
$props = Get-Content "$HOME\.uaalertwidget-signing\keystore.properties"
$storeLine = $props | Where-Object { $_ -match '^\s*storeFile\s*[=:]' } | Select-Object -First 1
if (-not $storeLine) { throw "No storeFile in keystore.properties" }
$store = ($storeLine -replace '^\s*storeFile\s*[=:]\s*', '') -replace '\\(.)', '$1'
if (-not [IO.Path]::IsPathRooted($store)) { $store = Join-Path "$PSScriptRoot\app" $store }
if (-not (Test-Path $store)) { throw "Key file not found: $store" }
if (-not (Test-Path app\google-services.json)) { throw "app\google-services.json missing" }

# The environment, open to version tags only, so a workflow on any branch cannot read the key.
gh api --method PUT "repos/$repo/environments/release" `
    -F 'deployment_branch_policy[protected_branches]=false' -F 'deployment_branch_policy[custom_branch_policies]=true' | Out-Null
$policies = gh api "repos/$repo/environments/release/deployment-branch-policies" --jq '.branch_policies[] | .type + ":" + .name'
if ($policies -notcontains 'tag:v*') {
    gh api --method POST "repos/$repo/environments/release/deployment-branch-policies" -f 'name=v*' -f type=tag | Out-Null
}

[Convert]::ToBase64String([IO.File]::ReadAllBytes($store)) | gh secret set RELEASE_KEYSTORE --env release --repo $repo
(($props | Where-Object { $_ -notmatch '^\s*storeFile\s*[=:]' }) -join "`n") | gh secret set RELEASE_KEYSTORE_PROPERTIES --env release --repo $repo
Get-Content app\google-services.json -Raw | gh secret set GOOGLE_SERVICES_JSON --env release --repo $repo

Write-Host "Environment 'release' in $repo (version tags only) now holds:"
gh secret list --env release --repo $repo
