# How often was Tara downloaded, and how many phones use her? Asks GitHub, which counts both.
$ErrorActionPreference = 'Stop'
$all = Invoke-RestMethod 'https://api.github.com/repos/akhileshchandaluri/Tara/releases?per_page=100' -Headers @{ 'User-Agent' = 'Tara' } | ForEach-Object assets
function Sum($like) { [int](($all | Where-Object name -like $like | Measure-Object download_count -Sum).Sum) }
[pscustomobject]@{ 'Downloads, updates included' = Sum 'Tara-*.apk'; 'Phones that started her' = Sum 'phones.txt'; 'Phones this month' = Sum "$(Get-Date -Format 'yyyy-MM').txt" } | Format-List
$all | Where-Object name -like 'Tara-*.apk' | Select-Object @{ n = 'Version'; e = { $_.name -replace 'Tara-|\.apk' } }, @{ n = 'Downloads'; e = { $_.download_count } } | Format-Table -AutoSize
