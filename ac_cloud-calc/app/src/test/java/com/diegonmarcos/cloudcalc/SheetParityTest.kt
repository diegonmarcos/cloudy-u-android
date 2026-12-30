package com.diegonmarcos.cloudcalc

import android.content.Context
import com.diegonmarcos.cloudcalc.sheet.Workbook
import com.diegonmarcos.cloudcalc.sheetui.DirSheetFiles
import com.diegonmarcos.cloudcalc.sheetui.KvSheetFiles
import com.diegonmarcos.cloudcalc.sheetui.SheetClipboard
import com.diegonmarcos.cloudcalc.sheetui.SheetFiles
import com.diegonmarcos.cloudcalc.sheetui.SheetState
import com.diegonmarcos.fleet.platform.MemoryKvStore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

/** #2463 the Sheet page is shared with the web: the browser's store keeps the same workbooks under the same names as the APK's files. */
@RunWith(RobolectricTestRunner::class)
class SheetParityTest {
    private fun drive(files: SheetFiles): List<Any?> {
        var clip: Pair<String, String>? = null
        val clipboard = object : SheetClipboard {
            override fun set(tsv: String, formulas: String) { clip = tsv to formulas }
            override fun copyText(label: String, text: String) {}
            override fun read(onResult: (String?, String?) -> Unit) = onResult(clip?.first, null)
        }
        val st = SheetState(files)
        st.commit("2"); st.commit("=A1*3")
        st.select(0, 1); st.copy(clipboard); st.select(1, 1); st.paste(clipboard)
        st.save(); st.saveAs("Budget / 2026"); st.newWorkbook("Other")
        val kept = files.read("Budget _ 2026")!!
        val back = Workbook().apply { load(kept) }
        return listOf(files.names(), files.lastName, kept, back.raw("Sheet1", 1, 1), st.open("Workbook"), st.wb.raw("Sheet1", 0, 1))
    }

    @Test fun browserStoreKeepsWhatTheFilesKeep() {
        val app = RuntimeEnvironment.getApplication()
        val disk = drive(DirSheetFiles(File(app.filesDir, "parity"), app.getSharedPreferences("parity", Context.MODE_PRIVATE)))
        assertEquals(disk, drive(KvSheetFiles(MemoryKvStore())))
        assertEquals(listOf("Budget _ 2026", "Other", "Workbook"), disk[0])
    }
}
