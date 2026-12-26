package local.codex.mobile.ui
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import local.codex.mobile.core.*
import org.json.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Density
import java.io.File

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun shot(name:String,w:Int=390,h:Int=844,content: @Composable ()->Unit){
    val scene = ImageComposeScene(width=w*2,height=h*2,density=Density(2f),content=content)
    for(i in 0..8) {scene.render(i*200000000L).close(); Thread.sleep(40)}
    scene.render(2000000000L).use { img ->
        File("$name.png").writeBytes(img.encodeToData()!!.bytes)
        println("Rendered $name")
    }
    scene.close()
}
fun main(){
    java.util.Locale.setDefault(java.util.Locale.forLanguageTag("pt-BR"))
    val vm = MobileViewModel()
    val chat = JSONObject(File("chat.json").readText())
    val folders = JSONObject(File("folders.json").readText())
    val chats = JSONArray(File("chats.json").readText()).objects()
    val rates = JSONObject(File("limits.json").readText())
    val state = MobileState(accountLoaded=true,connected=true,account=obj("email" to "teste@example.org", "planType" to "Plus"), active="1",chat=chat,chats=chats,folders=folders,rateLimits=rates,startup=null)
    @Composable fun conversation(s:MobileState=state, compact:Boolean=true) {
        ChatScreen(s, vm, compact, {},{},{},{},{},{},{},{},{},null,{})
    }
    fun render(name:String,w:Int=390,h:Int=844,content:@Composable ()->Unit) {
        try { shot(name,w,h) { MobileTheme { Surface(Modifier.fillMaxSize(),color=Ink.Background) {content()} } } }
        catch(t:Throwable) {t.printStackTrace(); kotlin.system.exitProcess(1)}
    }
    @Composable fun side(){
       Surface(Modifier.fillMaxSize(),color=Ink.Surface) {ConversationList(state,{},{},{},{},vm)}
    }
    render("chat"){conversation()}
    render("settings"){ Settings(state,{},{},{},{},{},{},true,{},{},vm) }
    render("files"){ Explorer(state,vm,"browse",true,{},{}) }
    render("sidebar",310,844){side()}
    render("usage"){Usage(state,{},vm)}
    render("compact",320,650){conversation()}
    render("tablet",900,640){ Row(Modifier.fillMaxSize()){ Box(Modifier.weight(.32f)) { side() }; Box(Modifier.weight(.68f)){conversation(compact=false)} } }
    render("home"){conversation(state.copy(active=null,chat=null))}
    render("running"){conversation(state.copy(chat=JSONObject(File("running.json").readText())))}
    kotlin.system.exitProcess(0)
}
