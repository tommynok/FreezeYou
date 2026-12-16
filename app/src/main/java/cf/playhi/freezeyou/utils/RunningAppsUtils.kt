package cf.playhi.freezeyou.utils

import android.content.Context
import android.os.Build
import android.text.format.Formatter
import android.util.Log
import cf.playhi.freezeyou.R
import cf.playhi.freezeyou.storage.key.DefaultMultiProcessMMKVStorageStringKeys.selectFUFMode
import cf.playhi.freezeyou.utils.DebugModeUtils.isDebugModeEnabled
import kotlinx.coroutines.TimeoutCancellationException
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider
import java.util.concurrent.TimeoutException

/**
 * Android hides other apps' running processes from unprivileged callers since API 21, so a
 * "running apps" filter can only work in the modes that already carry elevated access (ROOT or
 * Shizuku) — same modes FUFSinglePackage already uses to freeze/unfreeze without root's usual
 * per-app sandbox restrictions.
 */
object RunningAppsUtils {

    private const val API_FREEZEYOU_ROOT_DISABLE_ENABLE = 2
    private const val API_FREEZEYOU_ROOT_UNHIDE_HIDE = 3
    private val ROOT_API_MODES = setOf(API_FREEZEYOU_ROOT_DISABLE_ENABLE, API_FREEZEYOU_ROOT_UNHIDE_HIDE)

    private const val API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE_UNTIL_USED = 8
    private const val API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE_USER = 9
    private const val API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE = 10
    private val SHIZUKU_API_MODES = setOf(
        API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE_UNTIL_USED,
        API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE_USER,
        API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE
    )

    private const val API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE_UNTIL_USED = 11
    private const val API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE_USER = 12
    private const val API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE = 13
    private val PORTER_API_MODES = setOf(
        API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE_UNTIL_USED,
        API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE_USER,
        API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE
    )

    @JvmStatic
    fun isRunningFilterAvailable(): Boolean {
        val apiMode = selectFUFMode.getValue()?.toIntOrNull() ?: return false
        return apiMode in ROOT_API_MODES || apiMode in SHIZUKU_API_MODES || apiMode in PORTER_API_MODES
    }

    /**
     * The freeze mode only decides which source to *try first*. All sources are independent of
     * it — a device can have root granted while running in a Shizuku or Porter freeze mode, and
     * any path can come back empty (no su binary, server not granted). Falling back to the
     * other sources turns that into a populated list instead of a silently empty one.
     */
    @JvmStatic
    fun getRunningPackages(context: Context): Set<String> {
        val apiMode = selectFUFMode.getValue()?.toIntOrNull()
        val sources: List<Pair<String, () -> Set<String>>> = when {
            apiMode in PORTER_API_MODES -> listOf(
                "porter" to { getPorterRunningPackages(context) },
                "shizuku" to { getShizukuRunningPackages(context) },
                "root" to { ProcessUtils.getRootRunningPackages() }
            )
            apiMode in SHIZUKU_API_MODES -> listOf(
                "shizuku" to { getShizukuRunningPackages(context) },
                "porter" to { getPorterRunningPackages(context) },
                "root" to { ProcessUtils.getRootRunningPackages() }
            )
            else -> listOf(
                "root" to { ProcessUtils.getRootRunningPackages() },
                "shizuku" to { getShizukuRunningPackages(context) },
                "porter" to { getPorterRunningPackages(context) }
            )
        }
        for ((index, source) in sources.withIndex()) {
            val packages = source.second()
            if (packages.isNotEmpty()) return packages
            if (isDebugModeEnabled() && index < sources.size - 1) {
                Log.e(
                    "DebugModeLogcat",
                    "getRunningPackages: ${source.first} empty, trying ${sources[index + 1].first}"
                )
            }
        }
        return emptySet()
    }

    data class ResourceUsage(val cpuPercent: Double?, val pssBytes: Long?)

    private const val RESOURCE_TIMEOUT_MS = 8_000L
    // Mirrors the root /proc scan budget: a Shizuku shell that stops answering must not wedge the
    // list worker forever, so the read goes through the deadline overload that can abandon it.
    private const val SHIZUKU_RUNNING_TIMEOUT_MS = 10_000L
    private const val CPU_MARKER = "__FREEZEYOU_CPU__"
    // No "dumpsys -t": a self-timeout truncates meminfo under load and drops apps' RAM rows.
    // Mirrors tinykit: meminfo's "Total PSS by process" section defines the running list, top adds CPU.
    internal const val RESOURCE_COMMAND =
        "dumpsys meminfo 2>/dev/null | sed -n '/Total PSS by process:/,/^$/p' & " +
            "memory_pid=\$!; " +
            "cpu_output=\$(top -b -n 2 -d 1 -o PID,%CPU,ARGS 2>/dev/null); " +
            "wait \"\$memory_pid\"; printf '\\n__FREEZEYOU_CPU__\\n%s\\n' \"\$cpu_output\""
    private val memoryRow = Regex("^\\s*([\\d,]+)K:\\s+(\\S+)\\s+\\(pid\\s+(\\d+)(?:\\s|\\)).*")
    // tinykit's CPUINFO: a data row begins with PID then %CPU. Matching it per line (find, not a
    // header-gated matchEntire) skips top's headers and summary lines on their own, so a header
    // layout we did not anticipate cannot wipe every CPU value. The later sample overwrites earlier.
    private val cpuRow = Regex("^\\s*(\\d+)\\s+([\\d.]+)\\s+(\\S+)")

    @JvmStatic
    fun shouldIncludeRunningPackage(
        packageName: String,
        runningPackages: Set<String>,
        runningUsage: Map<String, ResourceUsage>
    ): Boolean =
        if (runningUsage.isNotEmpty()) {
            runningUsage.containsKey(packageName)
        } else {
            runningPackages.contains(packageName)
        }

    @JvmStatic
    fun getResourceUsage(context: Context, packageNames: Set<String>): Map<String, ResourceUsage> {
        if (packageNames.isEmpty()) return emptyMap()
        val apiMode = selectFUFMode.getValue()?.toIntOrNull()
        val backends = when {
            apiMode in PORTER_API_MODES -> listOf(
                PrivilegedShellUtils.Backend.PORTER,
                PrivilegedShellUtils.Backend.SHIZUKU,
                PrivilegedShellUtils.Backend.ROOT
            )
            apiMode in SHIZUKU_API_MODES -> listOf(
                PrivilegedShellUtils.Backend.SHIZUKU,
                PrivilegedShellUtils.Backend.PORTER,
                PrivilegedShellUtils.Backend.ROOT
            )
            else -> listOf(
                PrivilegedShellUtils.Backend.ROOT,
                PrivilegedShellUtils.Backend.SHIZUKU,
                PrivilegedShellUtils.Backend.PORTER
            )
        }
        return collectResourceUsage(
            backends = backends,
            packageNames = packageNames,
            isBackendAvailable = { backend ->
                when (backend) {
                    PrivilegedShellUtils.Backend.PORTER -> PrivilegedShellUtils.isPorterAvailable(context)
                    PrivilegedShellUtils.Backend.SHIZUKU -> PrivilegedShellUtils.isShizukuAvailable(context)
                    else -> true
                }
            },
            runCommand = { backend ->
                when (backend) {
                    PrivilegedShellUtils.Backend.PORTER ->
                        PrivilegedShellUtils.runPorterCommand(RESOURCE_COMMAND, RESOURCE_TIMEOUT_MS)
                    PrivilegedShellUtils.Backend.SHIZUKU ->
                        PrivilegedShellUtils.runShizukuCommand(RESOURCE_COMMAND, RESOURCE_TIMEOUT_MS)
                    else ->
                        PrivilegedShellUtils.runRootCommand(RESOURCE_COMMAND, RESOURCE_TIMEOUT_MS)
                }
            }
        )
    }

    internal fun collectResourceUsage(
        backends: List<PrivilegedShellUtils.Backend>,
        packageNames: Set<String>,
        isBackendAvailable: (PrivilegedShellUtils.Backend) -> Boolean,
        runCommand: (PrivilegedShellUtils.Backend) -> PrivilegedShellUtils.CommandResult,
        onFailure: (PrivilegedShellUtils.Backend, Exception, Boolean) -> Unit = { backend, e, timedOut ->
            if (isDebugModeEnabled()) {
                val message = if (timedOut) {
                    "getResourceUsage timed out on $backend"
                } else {
                    "getResourceUsage failed"
                }
                Log.e("DebugModeLogcat", message, e)
            }
        }
    ): Map<String, ResourceUsage> {
        if (packageNames.isEmpty()) return emptyMap()
        for (backend in backends) {
            if (Thread.currentThread().isInterrupted) return emptyMap()
            try {
                if (!isBackendAvailable(backend)) continue
                val result = runCommand(backend)
                if (result.exitCode != 0) continue
                val usage = parseResourceUsage(result.output, packageNames)
                if (usage.isNotEmpty()) return usage
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                return emptyMap()
            } catch (e: TimeoutException) {
                // The backend is reachable, but dumpsys meminfo itself exceeded the deadline
                // under load. Retrying the exact same command on another backend would just add
                // another 8s stall against the same busy system_server.
                onFailure(backend, e, true)
                return emptyMap()
            } catch (e: TimeoutCancellationException) {
                onFailure(backend, e, true)
                return emptyMap()
            } catch (e: Exception) {
                onFailure(backend, e, false)
            }
        }
        return emptyMap()
    }

    @JvmStatic
    fun parseResourceUsage(output: String, packageNames: Set<String>): Map<String, ResourceUsage> {
        val sections = output.split(CPU_MARKER, limit = 2)
        val memory = linkedMapOf<Int, Pair<String, Long>>()
        for (line in sections[0].lineSequence()) {
            val match = memoryRow.matchEntire(line) ?: continue
            val kb = match.groupValues[1].replace(",", "").toLongOrNull() ?: continue
            if (kb > Long.MAX_VALUE / 1024) continue
            val pid = match.groupValues[3].toIntOrNull()?.takeIf { it > 0 } ?: continue
            memory[pid] = match.groupValues[2] to kb * 1024
        }
        val cpu = linkedMapOf<Int, Pair<String, Double>>()
        if (sections.size == 2) {
            for (line in sections[1].lineSequence()) {
                val match = cpuRow.find(line) ?: continue
                val pid = match.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: continue
                val percent = match.groupValues[2].toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
                cpu[pid] = match.groupValues[3] to percent
            }
        }
        val usage = linkedMapOf<String, ResourceUsage>()
        // The running list is meminfo's processes, like tinykit: a process with no PSS row (a
        // service-only PID such as Farvater) is not a running app and contributes nothing here.
        for ((pid, mem) in memory) {
            val name = mem.first
            if (name == "top") continue
            val packageName = name.substringBefore(':')
            if (packageName !in packageNames) continue
            // A reused PID must not borrow another process' CPU; an absent top sample reads as idle.
            val load = cpu[pid]?.takeIf { it.first == name }?.second ?: 0.0
            val bytes = mem.second
            val previous = usage[packageName]
            usage[packageName] = if (previous == null) {
                ResourceUsage(load, bytes)
            } else {
                val cpuSum = (previous.cpuPercent ?: 0.0) + load
                val pssPrev = previous.pssBytes ?: 0L
                val pssSum = if (pssPrev <= Long.MAX_VALUE - bytes) pssPrev + bytes else pssPrev
                ResourceUsage(cpuSum, pssSum)
            }
        }
        return usage
    }

    @JvmStatic
    fun formatResourceUsage(context: Context, usage: ResourceUsage?): String {
        val cpu = usage?.cpuPercent?.let {
            String.format(context.resources.configuration.locale, "%.1f%%", it)
        } ?: "—"
        val memory = usage?.pssBytes?.let { Formatter.formatShortFileSize(context, it) } ?: "—"
        return context.getString(R.string.runningAppStats, cpu, memory)
    }

    private fun getShizukuRunningPackages(context: Context): Set<String> {
        val debug = isDebugModeEnabled()
        var process: java.lang.Process? = null
        try {
            if (Build.VERSION.SDK_INT < 23) return emptySet()

            if (!Shizuku.pingBinder()) {
                ShizukuProvider.requestBinderForNonProviderProcess(context)
                var waited = 0
                while (!Shizuku.pingBinder() && waited < 3000) {
                    Thread.sleep(50)
                    waited += 50
                }
                if (!Shizuku.pingBinder()) {
                    if (debug) Log.e("DebugModeLogcat", "getShizukuRunningPackages: binder never came alive")
                    return emptySet()
                }
            }

            // The binder route (IActivityManager$Stub.asInterface via reflection) is a dead end:
            // that hidden API is max-target-R, blocked outright for targetSdk 31+, so
            // Class.getMethod throws before any binder call — IPackageManager's asInterface only
            // survives because it stayed on the warn-but-allow list. The shell route runs the
            // same /proc scan as the root path, as the user Shizuku itself runs under (root via
            // Sui, shell via adb): no hidden API in the chain.
            // Commands are joined with ";" and not "&&": the /proc scan loop can exit non-zero
            // (an unreadable cmdline fails the last "read"), and "&&" would then skip the
            // markers and ps fallbacks entirely — the same invariant the su path gets for free
            // by writing each command on its own line.
            process = Shizuku.newProcess(
                arrayOf("sh", "-c", ProcessUtils.RUNNING_PACKAGES_COMMANDS.joinToString("; ")),
                null, null
            )
            val packages = ProcessUtils.parseRunningPackages(process.inputStream, SHIZUKU_RUNNING_TIMEOUT_MS)
            process.waitFor()
            if (debug) {
                Log.e("DebugModeLogcat", "getShizukuRunningPackages: packages=${packages.size}")
            }
            return packages
        } catch (e: Exception) {
            e.printStackTrace()
            if (debug) Log.e("DebugModeLogcat", "getShizukuRunningPackages failed: $e")
            return emptySet()
        } finally {
            process?.destroy()
        }
    }

    /** Same /proc scan as the Shizuku path, run at Porter's identity; see its comment for why shell. */
    private fun getPorterRunningPackages(context: Context): Set<String> {
        val debug = isDebugModeEnabled()
        var process: java.lang.Process? = null
        try {
            if (!PorterShellUtils.isSupported()) return emptySet()
            if (PorterShellUtils.awaitConnectionBlocking(context) == null) {
                if (debug) Log.e("DebugModeLogcat", "getPorterRunningPackages: no connection")
                return emptySet()
            }
            process = PorterShellUtils.startCommandProcess(
                ProcessUtils.RUNNING_PACKAGES_COMMANDS.joinToString("; ")
            )
            val packages = ProcessUtils.parseRunningPackages(process.inputStream, SHIZUKU_RUNNING_TIMEOUT_MS)
            process.waitFor()
            if (debug) {
                Log.e("DebugModeLogcat", "getPorterRunningPackages: packages=${packages.size}")
            }
            return packages
        } catch (e: Exception) {
            e.printStackTrace()
            if (debug) Log.e("DebugModeLogcat", "getPorterRunningPackages failed: $e")
            return emptySet()
        } finally {
            process?.destroy()
        }
    }
}
