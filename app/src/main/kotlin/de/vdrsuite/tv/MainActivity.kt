package de.vdrsuite.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dagger.hilt.android.AndroidEntryPoint
import de.vdrsuite.tv.core.ui.theme.VdrSuiteTvTheme
import de.vdrsuite.tv.ui.VdrSuiteAppShell

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            VdrSuiteTvTheme {
                VdrSuiteAppShell()
            }
        }
    }
}
