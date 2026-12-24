package dev.forge.commandcenter.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import dev.forge.commandcenter.ui.screens.AgentsScreen
import dev.forge.commandcenter.ui.screens.CommandScreen
import dev.forge.commandcenter.ui.screens.FtpClientPanel
import dev.forge.commandcenter.ui.screens.InfraScreen
import dev.forge.commandcenter.ui.screens.ProjectConfigScreen
import dev.forge.commandcenter.ui.screens.ReviewScreen
import dev.forge.commandcenter.ui.screens.TerminalScreen
import dev.forge.commandcenter.ui.theme.Theme

class ForgeApp : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Theme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Column {
                        AgentsScreen()
                        CommandScreen()
                        FtpClientPanel()
                        InfraScreen()
                        ProjectConfigScreen()
                        ReviewScreen()
                        TerminalScreen()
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
            ForgeApp()
        }
    }
}