# Сборка с видимым прогрессом. build_core.bat - только ядро, build_addon.bat - только аддон, build_mod.bat - оба.
# Build with visible progress. build_core.bat - the core only, build_addon.bat - the addon only, build_mod.bat - both.
# Показывает строки Gradle, крутящийся индикатор с таймером и текущий этап по-русски.
# Полный вывод, как и раньше, пишется в build.log (строки BUILD STARTED / EXIT= / BUILD FINISHED сохранены).

param([ValidateSet('all', 'core', 'addon')][string]$Target = 'all')

$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
# Что собираем: задача Gradle и заголовок / What to build: the Gradle task and the title
$gradleTask = @{ all = 'build'; core = ':core:build'; addon = ':addon:build' }[$Target]
$title = @{ all = 'ядро Gravity Climb API + аддон Create & Aeronautics'; core = 'только ядро Gravity Climb API'; addon = 'только аддон Create & Aeronautics' }[$Target]
# Номер версии из gradle.properties / The version number from gradle.properties
function Get-Version([string]$name) {
    foreach ($l in [System.IO.File]::ReadAllLines((Join-Path $PSScriptRoot 'gradle.properties'))) {
        if ($l.StartsWith($name + '=')) { return $l.Substring($name.Length + 1).Trim() }
    }
    return '?'
}
$logPath = Join-Path $PSScriptRoot 'build.log'
$log = New-Object System.IO.StreamWriter($logPath, $false, (New-Object System.Text.UTF8Encoding($false)))
$log.AutoFlush = $true
$log.WriteLine('BUILD STARTED ' + (Get-Date -Format 'dd.MM.yyyy HH:mm:ss') + ' TARGET=' + $Target)

Write-Host '================================================' -ForegroundColor DarkGray
Write-Host (' Сборка: ' + $title) -ForegroundColor White
Write-Host ' Полный лог пишется в build.log' -ForegroundColor DarkGray
Write-Host ' Первая сборка после перерыва может думать 1-2 минуты - это нормально' -ForegroundColor DarkGray
Write-Host '================================================' -ForegroundColor DarkGray

# Понятные названия этапов (по имени задачи Gradle)
function Get-StageName([string]$task) {
    switch -Regex ($task) {
        '^neoForm|^cacheVersion|^create1|^selectRaw|^supplyRaw|DownloadAssets|ExtractNatives|writeMinecraft' { return 'подготовка Minecraft (обычно из кэша)' }
        '^compileJava'      { return 'компиляция кода мода' }
        '^processResources' { return 'копирование ресурсов (json, переводы)' }
        '^classes'          { return 'классы готовы' }
        '^jar'              { return 'упаковка в .jar' }
        '^jarJar'           { return 'вложенные библиотеки' }
        'test|Test'         { return 'проверки (тестов нет, пропуск)' }
        '^assemble|^build|^check' { return 'завершение' }
        default             { return $task }
    }
}

$stage = 'запуск Gradle (настройка проекта)'
$spin = @('|', '/', '-', '\')
$spinIndex = 0
$sw = [System.Diagnostics.Stopwatch]::StartNew()
$statusShown = $false

function Clear-Status {
    if ($script:statusShown) {
        Write-Host ("`r" + (' ' * 78) + "`r") -NoNewline
        $script:statusShown = $false
    }
}

function Show-Status {
    $t = $sw.Elapsed.ToString('mm\:ss')
    $text = ('[' + $spin[$script:spinIndex % 4] + ' ' + $t + '] ' + $script:stage)
    if ($text.Length -gt 77) { $text = $text.Substring(0, 77) }
    Write-Host ("`r" + $text.PadRight(77)) -NoNewline -ForegroundColor Yellow
    $script:spinIndex++
    $script:statusShown = $true
}

function Write-GradleLine([string]$line, [bool]$isError) {
    $log.WriteLine($line)
    if ($line.Trim().Length -eq 0) { return }
    Clear-Status
    if ($line -match '^> Task :(\S+)') {
        $script:stage = Get-StageName $Matches[1]
        Write-Host ('[' + $sw.Elapsed.ToString('mm\:ss') + '] ' + $line) -ForegroundColor Cyan
    } elseif ($line -match '^> Configure project') {
        $script:stage = 'настройка проекта'
        Write-Host $line -ForegroundColor Cyan
    } elseif ($line -match '^Note:|^Примечание') {
        # заметки компилятора (например, «использует устаревший метод») - не ошибка
        Write-Host $line -ForegroundColor DarkGray
    } elseif ($isError -or $line -match 'error:|FAILED|FAILURE|Exception') {
        Write-Host $line -ForegroundColor Red
    } elseif ($line -match 'warning:|deprecated|Deprecated') {
        Write-Host $line -ForegroundColor DarkYellow
    } else {
        Write-Host $line
    }
}

# Gradle запускаем отдельным процессом и читаем его вывод построчно, не дожидаясь конца,
# а между строками крутим индикатор - так видно, что сборка жива, даже когда Gradle молчит.
$psi = New-Object System.Diagnostics.ProcessStartInfo
$psi.FileName = 'cmd.exe'
$psi.Arguments = '/c gradlew.bat ' + $gradleTask + ' --console=plain --stacktrace'
$psi.WorkingDirectory = $PSScriptRoot
$psi.UseShellExecute = $false
$psi.RedirectStandardOutput = $true
$psi.RedirectStandardError = $true
$psi.CreateNoWindow = $true
$proc = [System.Diagnostics.Process]::Start($psi)

$outTask = $proc.StandardOutput.ReadLineAsync()
$errTask = $proc.StandardError.ReadLineAsync()
$lastSpin = [System.Diagnostics.Stopwatch]::StartNew()

while ($outTask -or $errTask) {
    $didWork = $false
    if ($outTask -and $outTask.IsCompleted) {
        $line = $outTask.Result
        if ($null -eq $line) { $outTask = $null } else { Write-GradleLine $line $false; $outTask = $proc.StandardOutput.ReadLineAsync() }
        $didWork = $true
    }
    if ($errTask -and $errTask.IsCompleted) {
        $line = $errTask.Result
        if ($null -eq $line) { $errTask = $null } else { Write-GradleLine $line $true; $errTask = $proc.StandardError.ReadLineAsync() }
        $didWork = $true
    }
    if (-not $didWork) {
        if ($lastSpin.ElapsedMilliseconds -ge 150) { Show-Status; $lastSpin.Restart() }
        Start-Sleep -Milliseconds 50
    }
}
$proc.WaitForExit()
$code = $proc.ExitCode
Clear-Status

$log.WriteLine('EXIT=' + $code)
$log.WriteLine('BUILD FINISHED ' + (Get-Date -Format 'dd.MM.yyyy HH:mm:ss'))
$log.Close()

$total = $sw.Elapsed.ToString('mm\:ss')
Write-Host ''
if ($code -eq 0) {
    Write-Host '================================================' -ForegroundColor Green
    Write-Host (' СБОРКА УСПЕШНА за ' + $total) -ForegroundColor Green
    if ($Target -ne 'addon') { Write-Host (' Ядро:  core\build\libs\gravity_climb_api-' + (Get-Version 'core_version') + '.jar') -ForegroundColor Green }
    if ($Target -ne 'core') { Write-Host (' Аддон: addon\build\libs\gravity_climb_create-' + (Get-Version 'addon_version') + '.jar') -ForegroundColor Green }
    Write-Host ' Тест: run_client.bat (ядро + аддон) или run_client_core.bat (только ядро)' -ForegroundColor Green
    Write-Host '================================================' -ForegroundColor Green
} else {
    Write-Host '================================================' -ForegroundColor Red
    Write-Host (' ОШИБКА СБОРКИ (код ' + $code + ') за ' + $total) -ForegroundColor Red
    Write-Host ' Красные строки выше - причина. Полный лог: build.log' -ForegroundColor Red
    Write-Host '================================================' -ForegroundColor Red
}
exit $code
