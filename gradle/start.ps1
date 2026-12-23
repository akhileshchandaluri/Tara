# Runs Gradle with Java directly, so nothing here needs cmd.exe or administrator rights.
# Uses the tools in .sdk when they are there, and the Gradle wrapper otherwise.
$root = Split-Path $PSScriptRoot
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
# Some Windows accounts have a name that Java's helper sockets can't live with, so they get a plain folder.
$tmp = Join-Path $root 'build/tmp'; New-Item -Force -ItemType Directory $tmp | Out-Null
$env:JAVA_TOOL_OPTIONS = '-Djdk.net.unixdomain.tmpdir=' + $tmp.Replace('\', '/')
if (Test-Path "$root/.sdk/platforms") { $env:ANDROID_HOME = "$root/.sdk" }
$own = "$root/.sdk/gradle-8.11.1/lib/gradle-gradle-cli-main-8.11.1.jar"
if (Test-Path $own) { & $java -Xmx64m -classpath $own org.gradle.launcher.GradleMain -p $root --console=plain @args }
else { & $java -Xmx64m -classpath "$root/gradle/wrapper/gradle-wrapper.jar" org.gradle.wrapper.GradleWrapperMain -p $root --console=plain @args }
