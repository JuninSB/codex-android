from pathlib import Path
import json,time
def save(name,obj):Path(name+'.json').write_text(json.dumps(obj))
project='/sdcard/Projetos/Agenda'
chats=[]
for idx,title in enumerate(['Ajustar navegação no celular','Busca de eventos','Calendário semanal','Importação de contatos','Tratamento de fuso horário','Estrutura do banco de dados','Ícones do Android','Guia de configuração']):
    chats.append(dict(id=str(idx+1),title=title,pinned=idx==2,cwd=project if idx<4 else '/sdcard/Projetos/Contatos',running=idx==1))
save('chats',chats)
save('folders',dict(location=project,parent='/sdcard/Projetos',folders=['app','assets','docs','scripts','src','tests'],files=['build.gradle.kts','gradle.properties','README.md','settings.gradle.kts']))
save('limits',dict(rateLimits=dict(primary=dict(windowDurationMins=300,usedPercent=26,resetsAt=int(time.time()+12000)),secondary=dict(windowDurationMins=10080,usedPercent=63,resetsAt=int(time.time()+140000)))))
chat=dict(**chats[0],thread='test',model='Codex',compactions=1,usage=dict(total=dict(inputTokens=90614,cachedInputTokens=69020,outputTokens=10241,reasoningOutputTokens=2100,totalTokens=100855),last=dict(totalTokens=38193),modelContextWindow=128000),messages=[
dict(id='1',type='user',text='Adapte a navegação para telas pequenas e rode os testes.'),
dict(id='2',type='command',text='ls -al app/src',status='completed',exit=0,environment='Ubuntu'),
dict(id='3',type='command',text='rg "NavigationBar" app/src',status='completed',exit=0,environment='Ubuntu'),
dict(id='4',type='change',status='completed',changes=[dict(path='app/ui/Navigation.kt',added=2,removed=1,diff='@@ -14,3 +14,4 @@\n-    NavigationRail()\n+    if (compact) BottomBar()\n+    else NavigationRail()\n }')]),
dict(id='5',type='command',text='./gradlew :app:testDebugUnitTest',status='completed',exit=0,environment='Ubuntu'),
dict(id='6',type='agent',text='A navegação agora fica **na parte inferior** em celulares. Em tablets, a barra continua na lateral.'),
dict(id='7',type='worked',durationMs=128000,finishedAt=int(time.time()*1000))
])
save('chat',chat)
chat['messages']=chat['messages'][:4]+[dict(id='5',type='command',text='./gradlew :app:testDebugUnitTest',status='inProgress',environment='Ubuntu',durationMs=23000,output='> Task :app:compileDebugKotlin\n> Task :app:testDebugUnitTest')]
chat['running']=True
save('running',chat)
