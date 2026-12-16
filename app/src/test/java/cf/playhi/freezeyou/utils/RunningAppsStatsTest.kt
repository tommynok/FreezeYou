package cf.playhi.freezeyou.utils

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeoutException

class RunningAppsStatsTest {
    private val packages = setOf("com.example.app", "com.example.other")

    @Test
    fun combinesSubprocessesByPackageAndUsesTheLatestCpuSample() {
        val usage = parse(
            """
                Total PSS by process:
                  1,024K: com.example.app (pid 101 / activities)
                  512K: com.example.app:worker (pid 102)
                  256K: com.example.other (pid 103)
                __FREEZEYOU_CPU__
                  PID %CPU ARGS
                  101 99.0 com.example.app
                  102 98.0 com.example.app:worker
                  103 40.0 com.example.other
                  PID %CPU ARGS
                  101 12.5 com.example.app
                  102 3.5 com.example.app:worker
                  103 0.0 com.example.other
            """
        )
        assertEquals(RunningAppsUtils.ResourceUsage(16.0, 1536L * 1024), usage["com.example.app"])
        assertEquals(RunningAppsUtils.ResourceUsage(0.0, 256L * 1024), usage["com.example.other"])
    }

    @Test
    fun cpuParsingDoesNotDependOnTheTopHeaderLayout() {
        val usage = parse(
            """
                  512K: com.example.app (pid 101)
                __FREEZEYOU_CPU__
                  PID %CPU[ARGS]
                  101 90.0 com.example.app
                  PID %CPU[ARGS]
                  101 12.0 com.example.app
            """
        )
        assertEquals(RunningAppsUtils.ResourceUsage(12.0, 512L * 1024), usage["com.example.app"])
        assertEquals(
            usage,
            parse("""
                  512K: com.example.app (pid 101)
                __FREEZEYOU_CPU__
                  PID[%CPU] ARGS
                  PID[%CPU] ARGS
                  101 12.0 com.example.app
            """)
        )
        assertEquals(
            usage,
            parse("""
                  512K: com.example.app (pid 101)
                __FREEZEYOU_CPU__
                Tasks: 2 total, 1 running
                800%cpu 10%user 0%nice
                  101 12.0 com.example.app
            """)
        )
    }

    @Test
    fun aSingleCpuSampleIsUsedAsTheLatestReading() {
        val usage = parse(
            """
                  512K: com.example.app (pid 101)
                __FREEZEYOU_CPU__
                  PID %CPU ARGS
                  101 90.0 com.example.app
            """
        )
        assertEquals(RunningAppsUtils.ResourceUsage(90.0, 512L * 1024), usage["com.example.app"])
    }

    @Test
    fun aProcessThatLeftTopKeepsItsLastCpuReading() {
        val usage = parse(
            """
                  512K: com.example.app (pid 101)
                __FREEZEYOU_CPU__
                  PID %CPU ARGS
                  101 90.0 com.example.app
                  PID %CPU ARGS
                  103 4.0 com.example.other
            """
        )
        assertEquals(RunningAppsUtils.ResourceUsage(90.0, 512L * 1024), usage["com.example.app"])
        assertNull(usage["com.example.other"])
    }

    @Test
    fun partialCpuCoveragePreservesKnownMemoryAndCpu() {
        val usage = parse(
            """
                  512K: com.example.app (pid 101)
                  128K: com.example.app:worker (pid 102)
                __FREEZEYOU_CPU__
                  PID %CPU ARGS
                  PID %CPU ARGS
                  101 12.0 com.example.app
            """
        )
        assertEquals(RunningAppsUtils.ResourceUsage(12.0, 640L * 1024), usage["com.example.app"])
    }

    @Test
    fun subprocessAbsentFromMeminfoIsNotCounted() {
        val usage = parse(
            """
                  512K: com.example.app (pid 101)
                __FREEZEYOU_CPU__
                  PID %CPU ARGS
                  PID %CPU ARGS
                  101 2.0 com.example.app
                  102 14.0 com.example.app:service
            """
        )
        assertEquals(RunningAppsUtils.ResourceUsage(2.0, 512L * 1024), usage["com.example.app"])
    }

    @Test
    fun processWithoutMeminfoRowIsNotARunningApp() {
        val usage = parse(
            """
                __FREEZEYOU_CPU__
                  PID %CPU ARGS
                  PID %CPU ARGS
                  201 14.0 com.example.app:service
            """
        )
        assertTrue(usage.isEmpty())
    }

    @Test
    fun duplicateNamesWithDifferentPidsAreSummedOnceEach() {
        val usage = parse(
            """
                  512K: com.example.app (pid 101)
                  128K: com.example.app (pid 102)
                  512K: com.example.app (pid 101)
                __FREEZEYOU_CPU__
                  PID %CPU ARGS
                  PID %CPU ARGS
                  101 150.0 com.example.app
                  102 25.0 com.example.app
            """
        )
        assertEquals(RunningAppsUtils.ResourceUsage(175.0, 640L * 1024), usage["com.example.app"])
    }

    @Test
    fun pidReuseDoesNotBorrowAnotherProcessCpu() {
        val usage = parse(
            """
                  512K: com.example.app (pid 101)
                __FREEZEYOU_CPU__
                  PID %CPU ARGS
                  PID %CPU ARGS
                  101 12.0 com.example.other
            """
        )
        assertEquals(RunningAppsUtils.ResourceUsage(0.0, 512L * 1024), usage["com.example.app"])
        assertNull(usage["com.example.other"])
    }

    @Test
    fun ignoresNativeProcessesAndUnrelatedPackagePrefixes() {
        val usage = parse(
            """
                  512K: surfaceflinger (pid 101)
                  128K: com.example.app.unrelated (pid 102)
                  64K: :worker (pid 103)
                __FREEZEYOU_CPU__
                  PID %CPU ARGS
                  PID %CPU ARGS
                  101 10.0 surfaceflinger
                  102 12.0 com.example.app.unrelated
                  103 1.0 :worker
            """
        )
        assertTrue(usage.isEmpty())
    }

    @Test
    fun missingCpuOutputReadsAsIdle() {
        assertEquals(
            RunningAppsUtils.ResourceUsage(0.0, 512L * 1024),
            parse("512K: com.example.app (pid 101)")["com.example.app"]
        )
    }

    @Test
    fun malformedNumbersAndDeniedCommandsDoNotBecomeZeroUsage() {
        assertTrue(parse("Permission denied\n__FREEZEYOU_CPU__\ntop: bad -o").isEmpty())
        assertTrue(parse("").isEmpty())
        val usage = parse(
            """
                  999999999999999999999999K: com.example.app (pid 101)
                  9223372036854775807K: com.example.app (pid 102)
                  512K: com.example.other (pid 9999999999999999999)
                __FREEZEYOU_CPU__
                  PID %CPU ARGS
                  PID %CPU ARGS
                  101 NaN com.example.app
                  102 1.2.3 com.example.app
                  9999999999999999999 1.0 com.example.other
            """
        )
        assertTrue(usage.isEmpty())
    }

    @Test
    fun shouldIncludeRunningPackageUsesUsageWhenAvailableAndFallsBackToPackagesWhenEmpty() {
        val usage = mapOf("com.example.app" to RunningAppsUtils.ResourceUsage(1.0, 1024L))
        assertTrue(RunningAppsUtils.shouldIncludeRunningPackage("com.example.app", packages, usage))
        assertFalse(RunningAppsUtils.shouldIncludeRunningPackage("com.example.other", packages, usage))

        assertTrue(RunningAppsUtils.shouldIncludeRunningPackage("com.example.app", packages, emptyMap()))
        assertTrue(RunningAppsUtils.shouldIncludeRunningPackage("com.example.other", packages, emptyMap()))
        assertFalse(RunningAppsUtils.shouldIncludeRunningPackage("com.example.absent", packages, emptyMap()))
    }

    @Test
    fun collectResourceUsageStopsOnTimeoutInsteadOfCascadingAcrossBackends() {
        val attempted = mutableListOf<PrivilegedShellUtils.Backend>()
        val result = RunningAppsUtils.collectResourceUsage(
            backends = listOf(
                PrivilegedShellUtils.Backend.PORTER,
                PrivilegedShellUtils.Backend.ROOT
            ),
            packageNames = packages,
            isBackendAvailable = { true },
            runCommand = { backend ->
                attempted += backend
                throw TimeoutException("dumpsys meminfo timed out")
            },
            onFailure = { _, _, _ -> }
        )
        assertTrue(result.isEmpty())
        assertEquals(listOf(PrivilegedShellUtils.Backend.PORTER), attempted)
    }

    @Test
    fun collectResourceUsageStopsOnCoroutineTimeoutFromPorter() {
        val attempted = mutableListOf<PrivilegedShellUtils.Backend>()
        val result = RunningAppsUtils.collectResourceUsage(
            backends = listOf(
                PrivilegedShellUtils.Backend.PORTER,
                PrivilegedShellUtils.Backend.ROOT
            ),
            packageNames = packages,
            isBackendAvailable = { true },
            runCommand = { backend ->
                attempted += backend
                runBlocking {
                    withTimeout(1L) {
                        kotlinx.coroutines.delay(50L)
                        PrivilegedShellUtils.CommandResult(0, "")
                    }
                }
            },
            onFailure = { _, _, _ -> }
        )
        assertTrue(result.isEmpty())
        assertEquals(listOf(PrivilegedShellUtils.Backend.PORTER), attempted)
    }

    @Test
    fun collectResourceUsageStillFallsBackOnNonTimeoutBackendFailure() {
        val attempted = mutableListOf<PrivilegedShellUtils.Backend>()
        val result = RunningAppsUtils.collectResourceUsage(
            backends = listOf(
                PrivilegedShellUtils.Backend.PORTER,
                PrivilegedShellUtils.Backend.ROOT
            ),
            packageNames = packages,
            isBackendAvailable = { true },
            runCommand = { backend ->
                attempted += backend
                if (backend == PrivilegedShellUtils.Backend.PORTER) {
                    throw IllegalStateException("Porter is not connected")
                }
                PrivilegedShellUtils.CommandResult(0, "512K: com.example.app (pid 101)")
            },
            onFailure = { _, _, _ -> }
        )
        assertEquals(
            listOf(PrivilegedShellUtils.Backend.PORTER, PrivilegedShellUtils.Backend.ROOT),
            attempted
        )
        assertEquals(RunningAppsUtils.ResourceUsage(0.0, 512L * 1024), result["com.example.app"])
    }

    private fun parse(output: String) = RunningAppsUtils.parseResourceUsage(output.trimIndent(), packages)
}
