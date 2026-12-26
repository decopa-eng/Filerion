package research.filerion.spike

import android.app.Activity
import android.os.Bundle
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.platform.ComposeView

class ProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ComposeView(this).apply {
            setContent { BasicText("Isolated research fixture") }
        })
    }
}
