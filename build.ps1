param(
    [string]$JdkHome = $env:JAVA_HOME,
    [switch]$Verify,
    [switch]$VerifyGui
)

$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
if ($JdkHome) {
    $bin = Join-Path $JdkHome 'bin'
} else {
    $compiler = (Get-Command javac.exe -CommandType Application).Source
    $bin = Split-Path -Parent $compiler
    if (-not (Test-Path -LiteralPath (Join-Path $bin 'jar.exe'))) {
        # Oracle's javapath directory can contain javac.exe but omit jar.exe.
        $settings = & {
            $ErrorActionPreference = 'Continue'
            & $compiler -J-XshowSettings:properties -version 2>&1
        }
        $jdkHomeSetting = $settings | ForEach-Object { $_.ToString() } |
            Where-Object { $_ -match '^\s*java\.home\s*=' } | Select-Object -First 1
        if (-not $jdkHomeSetting) {
            throw 'Could not find the JDK. Set JAVA_HOME or pass -JdkHome to build.ps1.'
        }
        $bin = Join-Path ($jdkHomeSetting -replace '^\s*java\.home\s*=\s*', '').Trim() 'bin'
    }
}

$javac = Join-Path $bin 'javac.exe'
$java = Join-Path $bin 'java.exe'
$jar = Join-Path $bin 'jar.exe'
foreach ($tool in @($javac, $java, $jar)) {
    if (-not (Test-Path -LiteralPath $tool -PathType Leaf)) {
        throw "Required JDK tool missing: $tool"
    }
}

$build = Join-Path $root 'build'
New-Item -ItemType Directory -Path $build -Force | Out-Null
$stage = Join-Path $build ('compile-' + [Guid]::NewGuid().ToString('N'))
$classes = Join-Path $stage 'classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null
try {
    $source = @(Get-ChildItem -LiteralPath (Join-Path $root 'src\main\java') -Filter '*.java' -File -Recurse |
        ForEach-Object { $_.FullName })
    & $javac --release 11 -encoding UTF-8 -Xlint:all -d $classes $source
    if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed.' }
    Copy-Item -LiteralPath (Join-Path $root 'src\main\resources\fish_real.txt') -Destination $classes

    if ($Verify -or $VerifyGui) {
        $tests = Join-Path $stage 'tests'
        New-Item -ItemType Directory -Path $tests | Out-Null
        $testSource = @(Get-ChildItem -LiteralPath (Join-Path $root 'src\test\java') -Filter '*.java' -File -Recurse |
            ForEach-Object { $_.FullName })
        & $javac --release 11 -encoding UTF-8 -Xlint:all -cp $classes -d $tests $testSource
        if ($LASTEXITCODE -ne 0) { throw 'Verification compilation failed.' }
        $arguments = @('-cp', ($classes + [IO.Path]::PathSeparator + $tests), 'marine.server.SmokeTest', $stage)
        if ($VerifyGui) { $arguments += 'gui' }
        & $java @arguments
        if ($LASTEXITCODE -ne 0) { throw 'Verification failed.' }
        if ($VerifyGui) {
            Copy-Item -LiteralPath (Join-Path $stage 'ui-preview.png') -Destination $build -Force
        }
    }

    $artifact = Join-Path $build 'marine-fish.jar'
    & $jar --create --file $artifact --main-class marine.ui.ClientMain -C $classes .
    if ($LASTEXITCODE -ne 0) { throw 'JAR packaging failed.' }
    Write-Output "Built $artifact"
} finally {
    $resolvedBuild = (Resolve-Path -LiteralPath $build).ProviderPath
    $resolvedStage = (Resolve-Path -LiteralPath $stage).ProviderPath
    if ((Split-Path -Parent $resolvedStage) -eq $resolvedBuild) {
        Remove-Item -LiteralPath $resolvedStage -Recurse -Force
    }
}
