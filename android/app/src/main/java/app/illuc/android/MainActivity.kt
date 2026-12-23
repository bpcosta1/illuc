package app.illuc.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.compose.viewModel
import app.illuc.android.ui.IllucApp
import app.illuc.android.ui.state.IllucViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as IllucApplication
        setContent {
            val vm: IllucViewModel = viewModel(
                factory = IllucViewModel.factory(
                    repository = app.repository,
                    networkMonitor = app.networkMonitor,
                ),
            )
            IllucApp(viewModel = vm)
        }
    }
}
