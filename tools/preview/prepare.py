import re,pathlib
P=pathlib.Path
u=P('../../app/src/main/java/local/codex/mobile/ui')
c=u.parent/'core'
r=P('../../app/src/main/res/drawable')
def get(path): return path.read_text()
def save(name,text):P(name+'.kt').write_text(text)
def src(name):return get(u/(name+'.kt')).replace('import androidx.compose.ui.platform.LocalContext\n','')
def seg(s,start,end):return s[s.index(start):s.index(end,s.index(start)+1)]
s=get(c/'MobileViewModel.kt')
save('Core','''package local.codex.mobile.core
import org.json.*
class CredentialLabel
'''+seg(get(c/'CodexClient.kt'),'internal fun JSONObject.string','internal class CodexHttpException')+
seg(get(c/'UbuntuRuntime.kt'),'internal data class StartupProgress','internal class UbuntuRuntime')+
seg(s,'internal data class QueuedMessage','internal class MobileViewModel')+'''
internal class MobileViewModel {
 fun compact(id:String){}
 fun usage(){}
 fun report(s:String){}
 fun removeQueued(s:String){}
 fun remove(a:Attachment){}
 fun approve(a:String,b:Boolean){}
 fun prompt(a:String){}
 fun send(){}
 fun setYolo(a:Boolean){}
 fun stopDeviceControl(){}
 fun stopTool(id:String,env:String?){}
 fun folders(a:String,b:Boolean,c:String){}
 fun chooseFolder(a:String,b:()->Unit){}
 fun attach(a:List<String>,b:()->Unit){}
 fun createFolder(a:String,b:String,c:String,d:Boolean,e:()->Unit,f:(String)->Unit){}
 fun requestDeviceControl(a:JSONObject){}
 fun answerQuestion(a:JSONObject,b:Any?){}
}
''')
save('Usage',get(c/'Usage.kt'))
app_version = re.search(r'versionName = "([^"]+)"', get(P('../../app/build.gradle.kts')))[1]
runtime_version = re.search(r'(?m)^codex_version=(.+)$', get(P('../../prepare-runtime.sh')))[1]
save('R','''package local.codex.mobile
object BuildConfig {const val VERSION_NAME="'''+app_version+'''"; const val CODEX_RUNTIME_VERSION="'''+runtime_version+'''"}
object R {object drawable {
'''+''.join('const val '+f.stem+'="'+f.name+'"\n' for f in r.glob('symbol_*.xml'))+'''const val ic_codex_official="ic_codex_official.png"
}}
''')
s=src('Design').replace('import androidx.annotation.DrawableRes','').replace('@DrawableRes id: Int','id: String')
save('Design',s)
s=src('Panels').replace('icon: Int','icon: String').replace('val context = LocalContext.current','val context = Unit')
s=s[:s.index('    if (showVolumes) {')] + s[s.index('    filePreview?.let'):]
s=s.replace('gapSize = 0.dp, drawStopIndicator = {}','')
s=s.replace('android.content.ActivityNotFoundException','java.lang.IllegalArgumentException')
save('Panels',s)
s=src('Chat').replace('val context = LocalContext.current','val context = Unit').replace('android.text.format.DateFormat.getTimeFormat(context)','java.text.SimpleDateFormat("HH:mm")')
s=s.replace('mutableStateOf(false) }\n    Column {\n        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp)','mutableStateOf(true) }\n    Column {\n        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp)')
save('Chat',s)
s=src('ActivityTimeline')
save('ActivityTimeline',s)
s=src('Markdown').replace('import local.codex.mobile.core.parseDiffLines','').replace('import androidx.compose.ui.graphics.asImageBitmap','')
s=s[:s.index('@Composable private fun ApkIcon')] + s[s.index('private val codeTokens'):]
s=s[:s.index('    if (expanded) Dialog')]+'}\n'
s=s.replace('android.net.Uri.encode(local ?: remote!!)','(local ?: remote!!)')
save('Markdown',s)
