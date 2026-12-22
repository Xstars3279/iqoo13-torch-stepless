param(
    [switch]$Install,
    [string]$Device = ""
)

$ErrorActionPreference = "Stop"

$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA\Android\Sdk" }
$bt = Join-Path $sdk "build-tools\36.0.0"
$jar = Join-Path $sdk "platforms\android-36\android.jar"
$jbrHome = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { "C:\Program Files\Android\Android Studio\jbr" }
$jbr = Join-Path $jbrHome "bin"
$cc = Join-Path $sdk "ndk\28.2.13676358\toolchains\llvm\prebuilt\windows-x86_64\bin\aarch64-linux-android35-clang.cmd"

$env:JAVA_HOME = $jbrHome
$env:PATH = "$jbr;$env:PATH"

Write-Host "[1/6] Building native torchd..."
New-Item -ItemType Directory -Force -Path "app\assets", "app\build\classes", "app\build\stub_classes", "app\build\dex" | Out-Null
& $cc -O2 -Wall -Wextra -pthread -o torchd torchd.c
if ($LASTEXITCODE -ne 0) { throw "clang failed" }
Copy-Item -Force "torchd" "app\assets\torchd"

Write-Host "[2/6] Compiling resources..."
& "$bt\aapt2.exe" compile --dir "app\res" -o "app\build\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }
& "$bt\aapt2.exe" link -o "app\build\unaligned.apk" -I $jar --manifest "app\AndroidManifest.xml" -A "app\assets" --java "app\build\gen" --min-sdk-version 26 --target-sdk-version 35 "app\build\res.zip"
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

Write-Host "[3/6] Compiling Xposed compile-only stubs..."
Remove-Item -Force -Recurse "app\build\stub_classes\*", "app\build\classes\*", "app\build\dex\*" -ErrorAction SilentlyContinue
$stubFiles = Get-ChildItem -Recurse "app\xposed-stubs" -Filter "*.java" | Select-Object -ExpandProperty FullName
& "$jbr\javac.exe" -encoding UTF-8 --release 8 -d "app\build\stub_classes" $stubFiles
if ($LASTEXITCODE -ne 0) { throw "javac stubs failed" }

Write-Host "[4/6] Compiling app & hook sources..."
$javaFiles = Get-ChildItem -Recurse "app\src", "app\build\gen" -Filter "*.java" | Select-Object -ExpandProperty FullName
& "$jbr\javac.exe" -encoding UTF-8 --release 8 -cp "$jar;app\build\stub_classes" -d "app\build\classes" $javaFiles
if ($LASTEXITCODE -ne 0) { throw "javac app failed" }

Write-Host "[5/6] Dexing & signing..."
$classFiles = Get-ChildItem -Recurse "app\build\classes" -Filter "*.class" | Select-Object -ExpandProperty FullName
& "$jbr\jar.exe" -cf "app\build\classes.jar" -C "app\build\classes" .
if ($LASTEXITCODE -ne 0) { throw "jar classes failed" }
& "$bt\d8.bat" --lib $jar --output "app\build\dex" "app\build\classes.jar"
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

Copy-Item -Force "app\build\unaligned.apk" "app\build\withdex.apk"
Push-Location "app\build\dex"
& "$jbr\jar.exe" -uf "..\withdex.apk" "classes.dex"
Pop-Location
& "$bt\zipalign.exe" -f -p 4 "app\build\withdex.apk" "app\build\aligned.apk"

$ks = "app\build\debug.keystore"
if (-not (Test-Path $ks)) {
    & "$jbr\keytool.exe" -genkeypair -keystore $ks -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
}
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:android --key-pass pass:android --out "TorchStepless.apk" "app\build\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner failed" }

Get-Item "TorchStepless.apk" | Select-Object Name, Length

if ($Install) {
    Write-Host "[6/6] Installing via adb root..."
    $adbArgs = if ($Device) { @("-s", $Device) } else { @() }
    & adb @adbArgs push TorchStepless.apk /data/local/tmp/TorchStepless.apk
    & adb @adbArgs shell "su -c 'touch /data/local/tmp/torch_cfg && chmod 666 /data/local/tmp/torch_cfg && pm install -r -t /data/local/tmp/TorchStepless.apk && am start -n com.iqoo.torchstepless/.SetupActivity && sleep 2 && killall com.android.systemui'"
}
