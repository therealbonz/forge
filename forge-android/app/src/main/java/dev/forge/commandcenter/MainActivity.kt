package dev.forge.commandcenter

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.forge.commandcenter.ui.ForgeApp
import dev.forge.commandcenter.ui.state.ForgeViewModel
import dev.forge.commandcenter.ui.theme.ForgeTheme

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ForgeTheme {
                val vm: ForgeViewModel = viewModel(factory = ForgeViewModel.factory(applicationContext))
                ForgeApp(viewModel = vm)
            }
        }
    }
}
