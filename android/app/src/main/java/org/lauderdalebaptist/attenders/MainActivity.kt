package org.lauderdalebaptist.attenders

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AttendersApp
        val repository = Repository(app.store, app.api, app.prefs)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF1F4E79),
                    secondary = Color(0xFF3D6F99),
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AttendersRoot(app.prefs, repository)
                }
            }
        }
    }
}
