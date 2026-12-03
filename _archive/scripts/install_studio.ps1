$ErrorActionPreference = 'Continue'
$env:TEMP = 'F:\vibecode\touping\.as_tmp'
$env:TMP  = $env:TEMP

# 1) 结束所有安装器进程（提权）
Start-Process -FilePath 'C:\Windows\System32\taskkill.exe' -ArgumentList '/F','/IM','android-studio-rabbit2-windows.exe' -Verb RunAs -Wait -ErrorAction SilentlyContinue
Start-Sleep -Seconds 2

# 2) 把残缺旧安装移走（提权）
$src = 'C:\Program Files\Android'
$dst = 'C:\Android_partial_backup'
if (Test-Path $src) {
  if (Test-Path $dst) {
    Start-Process -FilePath 'C:\Windows\System32\cmd.exe' -ArgumentList '/c','rmdir /s /q "C:\Android_partial_backup"' -Verb RunAs -Wait
  }
  Start-Process -FilePath 'C:\Windows\System32\cmd.exe' -ArgumentList '/c','move "C:\Program Files\Android" "C:\Android_partial_backup"' -Verb RunAs -Wait
  Write-Output ('moved_old_exists=' + (Test-Path $dst))
} else {
  Write-Output 'no_old_dir'
}

# 3) 提权静默安装到默认路径 C:\Program Files\Android\Android Studio
$p = Start-Process -FilePath 'F:\vibecode\touping\.downloads\android-studio-rabbit2-windows.exe' -ArgumentList '/S' -Verb RunAs -Wait -PassThru
Write-Output ('ExitCode=' + $p.ExitCode)

# 4) 校验
$exe = 'C:\Program Files\Android\Android Studio\bin\studio64.exe'
if (Test-Path $exe) { Write-Output 'STUDIO_OK' } else { Write-Output 'STUDIO_MISSING' }
