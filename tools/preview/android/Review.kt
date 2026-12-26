package local.codex.mobile.ui
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import local.codex.mobile.core.*
import org.json.*
import java.io.File

fun review(activity: ComponentActivity, screen: String) {
    val vm = MobileViewModel(activity.application)
    val chat = JSONObject(File("../preview/chat.json").readText())
    val state = MobileState(accountLoaded=true, connected=true, account=obj("email" to "teste@example.org"),
        active="1", chat=chat, chats=JSONArray(File("../preview/chats.json").readText()).objects(),
        folders=JSONObject(File("../preview/folders.json").readText()), startup=null)
    activity.setContent {
        MobileTheme {
            Surface(Modifier.fillMaxSize(), color=Ink.Background) {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    when(screen) {
                        "files" -> Explorer(state,vm,"browse",true,{},{})
                        "settings" -> Settings(state,{},{},{},{},{},{},true,{},{},vm)
                        else -> ChatScreen(state,vm,true,{},{},{},{},{},{},{},{},{},null,{})
                    }
                }
            }
        }
    }
}
