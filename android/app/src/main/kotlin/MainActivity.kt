// PACKAGE BLOCKED: final namespace/applicationId TBD (F.12 #5 / B-08).
// No package declaration until the architect finalizes the namespace;
// do not invent or reuse an old package name. See android/README.md.

import android.os.Bundle
import androidx.activity.ComponentActivity

/**
 * Single-activity host boundary. Compose content (setContent + NavHost)
 * is intentionally NOT wired in Foundation: design-system theme and
 * Navigation/Compose versions are BLOCKED/TBD (F.12 #5) and no feature
 * screens exist yet.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Deferred: setContent { HamsafarTheme { AppNavHost(...) } }
    }
}
