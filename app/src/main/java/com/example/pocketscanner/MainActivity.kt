package com.example.pocketscanner

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.pocketscanner.ui.camera.CameraScreen
import com.example.pocketscanner.ui.document.DocumentScreen
import com.example.pocketscanner.ui.editor.EditorScreen
import com.example.pocketscanner.ui.library.LibraryScreen
import com.example.pocketscanner.ui.review.ReviewScreen
import com.example.pocketscanner.ui.theme.PocketScannerTheme

object Routes {
    const val LIBRARY = "library"
    const val CAMERA = "camera/{docId}?fromReview={fromReview}"
    const val REVIEW = "review/{docId}"
    const val DOCUMENT = "document/{docId}"
    const val EDITOR = "editor/{docId}/{pageId}?crop={crop}"

    /** docId "new" starts a fresh draft on first capture. */
    fun camera(docId: String = "new", fromReview: Boolean = false) = "camera/$docId?fromReview=$fromReview"
    fun review(docId: String) = "review/$docId"
    fun document(docId: String) = "document/$docId"
    fun editor(docId: String, pageId: String, crop: Boolean) = "editor/$docId/$pageId?crop=$crop"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PocketScannerTheme { AppNav(rememberNavController()) }
        }
    }
}

@Composable
private fun AppNav(nav: NavHostController) {
    NavHost(navController = nav, startDestination = Routes.LIBRARY) {
        composable(Routes.LIBRARY) {
            LibraryScreen(
                onOpenCamera = { nav.navigate(Routes.camera()) },
                onOpenDocument = { nav.navigate(Routes.document(it)) },
                onOpenReview = { nav.navigate(Routes.review(it)) },
            )
        }

        composable(
            Routes.CAMERA,
            arguments = listOf(
                navArgument("docId") { type = NavType.StringType },
                navArgument("fromReview") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            val docId = entry.arguments?.getString("docId")?.takeIf { it != "new" }
            val fromReview = entry.arguments?.getBoolean("fromReview") ?: false
            CameraScreen(
                docId = docId,
                fromReview = fromReview,
                onClose = { nav.popBackStack() },
                onDone = { id ->
                    if (fromReview) {
                        nav.popBackStack()
                    } else {
                        nav.navigate(Routes.review(id)) { popUpTo(Routes.CAMERA) { inclusive = true } }
                    }
                },
            )
        }

        composable(Routes.REVIEW, arguments = listOf(navArgument("docId") { type = NavType.StringType })) { entry ->
            val docId = entry.arguments!!.getString("docId")!!
            ReviewScreen(
                docId = docId,
                onAdjust = { pageId -> nav.navigate(Routes.editor(docId, pageId, crop = true)) },
                onRetake = { nav.navigate(Routes.camera(docId, fromReview = true)) },
                onSaved = {
                    nav.navigate(Routes.document(docId)) { popUpTo(Routes.LIBRARY) }
                },
                onDiscarded = { nav.popBackStack(Routes.LIBRARY, inclusive = false) },
            )
        }

        composable(Routes.DOCUMENT, arguments = listOf(navArgument("docId") { type = NavType.StringType })) { entry ->
            val docId = entry.arguments!!.getString("docId")!!
            DocumentScreen(
                docId = docId,
                onBack = { nav.popBackStack(Routes.LIBRARY, inclusive = false) },
                onOpenPage = { pageId -> nav.navigate(Routes.editor(docId, pageId, crop = false)) },
                onAddPages = { nav.navigate(Routes.camera(docId)) },
            )
        }

        composable(
            Routes.EDITOR,
            arguments = listOf(
                navArgument("docId") { type = NavType.StringType },
                navArgument("pageId") { type = NavType.StringType },
                navArgument("crop") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            EditorScreen(
                docId = entry.arguments!!.getString("docId")!!,
                pageId = entry.arguments!!.getString("pageId")!!,
                startInCrop = entry.arguments?.getBoolean("crop") ?: false,
                onClose = { nav.popBackStack() },
            )
        }
    }
}
