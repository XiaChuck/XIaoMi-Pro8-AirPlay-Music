param([switch]$Preview, [string]$ToolRoot="$PSScriptRoot\..\Pro8-tools",
      [string]$Kotlin="$env:LOCALAPPDATA\Programs\IntelliJ IDEA\plugins\Kotlin\kotlinc")
$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
if (!$env:JAVA_HOME) { $env:JAVA_HOME="$env:LOCALAPPDATA\Programs\IntelliJ IDEA\jbr" }
$env:Path="$env:JAVA_HOME\bin;$env:Path"
function Confirm-Build { if ($LASTEXITCODE -ne 0) { throw "Build failed ($LASTEXITCODE)" } }
$t=(Resolve-Path $ToolRoot).Path
$bt="$t\android-15"
$api="$t\android.jar"
$stdlib="$t\kotlin-stdlib-2.0.21.jar"
$base='com.plx.lx04cast'
$id="$base.pro8"
$name='PRO8-Music-0.1.10-pro8.15'
if ($Preview) { $id+='.preview'; $name+='-preview' }
$out="$PSScriptRoot\build\$name"
$b="$out\$([Guid]::NewGuid().ToString('N').Substring(0,8))"
New-Item -ItemType Directory -Force -Path "$b\res","$b\gen","$b\java","$b\dex","$b\lib\armeabi-v7a"|Out-Null
$main="$PSScriptRoot\app\src\main"
$mf=(Get-Content "$main\AndroidManifest.xml" -Raw).Replace('<manifest xmlns:', '<manifest package="com.plx.lx04cast" xmlns:')
if ($Preview) { $mf=$mf.Replace('android:name=".BootReceiver"','android:name=".BootReceiver" android:enabled="false"') }
$mf | Set-Content "$b\AndroidManifest.xml" -Encoding utf8
& "$bt\aapt2.exe" compile --dir "$main\res" -o "$b\res.zip"
Confirm-Build
& "$bt\aapt2.exe" link -o "$b\base.apk" -I $api --java "$b\gen" --manifest "$b\AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 35 --version-code 26 --version-name '0.1.10-pro8.15' --rename-manifest-package $id "$b\res.zip"
Confirm-Build
javac --release 17 -d "$b\java" "$b\gen\com\plx\lx04cast\R.java"
Confirm-Build
[IO.Compression.ZipFile]::CreateFromDirectory("$b\java","$b\r.jar")
Confirm-Build
$src="$main\java"
if ($Preview) {
    Copy-Item -Recurse -LiteralPath $src -Destination "$b\demo"
    $src="$b\demo"
    $f="$src\com\plx\lx04cast\PlayerActivity.kt"
    (Get-Content $f -Raw).Replace('CastService.start(this)','Demo.populate()').Replace('LyricsRepository.fetch(query)', 'Demo.fetch(query)') |Set-Content $f -Encoding utf8
    $menuPath="$src\com\plx\lx04cast\ReceiverMenu.kt"
    (Get-Content $menuPath -Raw).Replace('CastService.applySettings(host)', 'Unit') | Set-Content $menuPath -Encoding utf8
    (Get-Content $f -Raw).Replace('CastService.toggle(this)','Unit').Replace('CastService.previous(this)','Unit').Replace('CastService.next(this)','Unit') |Set-Content $f -Encoding utf8
    Copy-Item "$PSScriptRoot\preview\Demo.kt" "$src\Demo.kt"
}
java -Xmx1536m -cp "$Kotlin\lib\*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -kotlin-home $Kotlin $src -language-version 2.0 -api-version 2.0 -no-stdlib -jvm-target 17 -classpath "$api;$b\r.jar;$stdlib" -no-reflect -nowarn -d "$b\app.jar"
Confirm-Build
java -Xmx1536m -cp "$bt\lib\d8.jar" com.android.tools.r8.D8 --min-api 26 --lib $api --output "$b\dex" "$b\app.jar" "$b\r.jar" $stdlib *> "$b\d8.log"
Confirm-Build
Copy-Item "$main\jniLibs\armeabi-v7a\*.so" "$b\lib\armeabi-v7a"
$zip=[IO.Compression.ZipFile]::Open("$b\base.apk",[IO.Compression.ZipArchiveMode]::Update)
try {
 foreach ($file in Get-ChildItem "$b\dex\*.dex","$b\lib\armeabi-v7a\*.so") {
    $path=if($file.Extension -eq ".so"){"lib/armeabi-v7a/"+$file.Name}else{$file.Name}
    [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$file.FullName,$path)|Out-Null
 }
} finally { $zip.Dispose() }
Confirm-Build
& "$bt\zipalign.exe" -f 4 "$b\base.apk" "$b\aligned.apk"
Confirm-Build
$ksDir="$HOME\.android\pro8-local"
New-Item -ItemType Directory -Force -Path $ksDir|Out-Null
$ks="$ksDir\release.p12"
if (!(Test-Path $ks)) {
    [Guid]::NewGuid().ToString('N') | Set-Content -Encoding ascii "$ksDir\local.pass"
    keytool -genkeypair -keystore $ks -alias pro8 -keyalg RSA -keysize 3072 -storepass:file "$ksDir\local.pass" -validity 10950 -dname 'CN=PRO 8 Music Local'
    Confirm-Build
}
java -jar "$bt\lib\apksigner.jar" sign --ks $ks --ks-pass "file:$ksDir\local.pass" --out "$out\$name.apk" "$b\aligned.apk"
Confirm-Build
java -jar "$bt\lib\apksigner.jar" verify "$out\$name.apk"
Confirm-Build
& "$bt\aapt.exe" dump badging "$out\$name.apk" | Select-String 'package:|launchable-activity|native-code'
Write-Output "$out\$name.apk"
