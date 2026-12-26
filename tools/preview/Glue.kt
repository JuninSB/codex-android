package local.codex.mobile.ui
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import local.codex.mobile.core.*
import org.json.JSONObject
import local.codex.mobile.R

internal fun externalFolderUri(path:String):String?=null
internal fun openExternalFolder(ctx:Unit,path:String){}
internal class ArtifactAccess{
 val connected = false
 fun media(path:String):String?=null
 fun resolve(path:String,allowBare:Boolean=false):String?=null
}
internal val LocalArtifactAccess = staticCompositionLocalOf<ArtifactAccess?> { null }
internal fun artifactLink(path:String)=path
internal fun isVideo(path:String)=false
internal fun isArtifactImage(path:String)=false
@Composable internal fun VideoPlayer(path:String){}
@Composable internal fun ApkIcon(path:String?){}
@Composable internal fun InlineArtifactImage(path:String,label:String){}
@Composable internal fun ConversationActions(chat:JSONObject, vm:MobileViewModel,close:()->Unit){}
@Composable internal fun ArtifactDialog(path:String,openDirectory:(String)->Unit,close:()->Unit){}
@Composable internal fun StartupShell(it:StartupProgress){}
@Composable internal fun IntegrationsSheet(s:MobileState,v:MobileViewModel,close:()->Unit){}
@Composable internal fun ProjectPreview(id:String,v:MobileViewModel,u:String?,close:()->Unit){}
@Composable internal fun CredentialSuggestions(s:MobileState,f:(String)->Unit){}
@Composable internal fun MessageActions(text:String,outgoing:Boolean,edit:(()->Unit)?=null,content:@Composable ()->Unit) {
 Column {
   content()
   if(!outgoing && text.isNotEmpty()) IconButton(onClick={}) {
      Symbol(R.drawable.symbol_content_copy,"Copiar resposta",color=Ink.Muted)
   }
 }
}
