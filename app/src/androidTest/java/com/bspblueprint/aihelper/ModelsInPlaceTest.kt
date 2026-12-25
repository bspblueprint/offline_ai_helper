package com.bspblueprint.aihelper

import android.app.Application
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bspblueprint.aihelper.llm.Models
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Run by itself by the workflow: puts the models where the app looks for them, for what is tested from outside the app. */
@RunWith(AndroidJUnit4::class)
class ModelsInPlaceTest {
    @Test fun putThemThere() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        TheModel.inPlace(app)
        assertTrue(File(Fetcher(app).dir, Models.GEMMA.file).length() == Models.GEMMA.bytes)
    }
}
