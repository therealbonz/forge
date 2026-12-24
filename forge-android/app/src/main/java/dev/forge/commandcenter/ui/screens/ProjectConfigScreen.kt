package dev.forge.commandcenter.ui.screens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import dev.forge.commandcenter.ui.theme.Theme

class ProjectConfigScreen : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Theme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column {
                        Text(text = "Project Configurations")
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun DefaultPreview() {
    Theme {
        Surface(color = MaterialTheme.colorScheme.background) {
            ProjectConfigScreen()
        }
    }
}