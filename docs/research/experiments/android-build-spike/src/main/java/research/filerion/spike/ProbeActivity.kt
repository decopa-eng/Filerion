package research.filerion.spike

import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ViewCompositionStrategy
import android.os.Bundle
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.platform.ComposeView

class ProbeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ComposeView(this).apply {
            id = R.id.probe_compose
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { BasicText("Isolated research fixture") }
        })
    }
}
