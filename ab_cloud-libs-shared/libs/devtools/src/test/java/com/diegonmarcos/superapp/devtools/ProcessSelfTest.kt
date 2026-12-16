package com.diegonmarcos.superapp.devtools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** #2141 the pure half of process/self: a member's own RSS and CPU, parsed from /proc text. */
class ProcessSelfTest {
    @Test fun rssComesFromVmRss() {
        assertEquals(123456L, ProcessSelf.rssKb("Name:\tx\nVmPeak:\t 999 kB\nVmRSS:\t  123456 kB\nThreads:\t3\n"))
        assertNull(ProcessSelf.rssKb("Name:\tx\n"))
    }

    @Test fun cpuTicksAreUtimePlusStimeEvenWithSpacesInTheName() {
        // pid (name with ) and spaces) S ppid pgrp session tty tpgid flags minflt cminflt majflt cmajflt utime stime ...
        val stat = "4000 (com.x (a b)) S 1 2 3 4 5 6 7 8 9 10 250 50 0 0 20 0 5 0 100"
        assertEquals(300L, ProcessSelf.cpuTicks(stat))
        assertNull(ProcessSelf.cpuTicks("garbage"))
    }

    @Test fun cpuPercentIsTicksOverWallTime() {
        assertEquals(50.0, ProcessSelf.cpuPercent(100, 120, 400, 100)!!, 0.001)   // 20 ticks in 0.4 s at 100/s = 50 % of one core
        assertNull(ProcessSelf.cpuPercent(5, 4, 400, 100)); assertNull(ProcessSelf.cpuPercent(1, 2, 0, 100))
    }
}
