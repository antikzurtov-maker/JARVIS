package com.t1deedyn.jarvis
import android.app.*
import android.content.Intent
import android.os.*
import android.speech.*

class VoiceCaptureService : Service() {
 private val h=Handler(Looper.getMainLooper())
 private var r:SpeechRecognizer?=null
 private var stopped=false
 private var wake=false
 private var awaiting=false
 companion object {
  const val ACTION_START="jarvis.voice.START"; const val ACTION_STOP="jarvis.voice.STOP"
  const val ACTION_STATUS="jarvis.voice.STATUS"; const val ACTION_COMMAND="jarvis.voice.COMMAND"
  const val EXTRA_MODE="mode"; const val EXTRA_TITLE="title"; const val EXTRA_DETAIL="detail"; const val EXTRA_TEXT="text"
  const val MODE_COMMAND="command"; const val MODE_WAKE="wake"
  @Volatile var isRunning=false; private set
  private const val CHANNEL="jarvis_voice"; private const val ID=734
 }
 override fun onCreate(){super.onCreate();if(Build.VERSION.SDK_INT>=26)getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"JARVIS голосовой режим",NotificationManager.IMPORTANCE_LOW));isRunning=true;startForeground(ID,notification("Микрофон активен"))}
 override fun onStartCommand(i:Intent?,f:Int,id:Int):Int {
  if(i?.action==ACTION_STOP){stopCapture();return START_NOT_STICKY}
  if(i?.action==ACTION_START){wake=i.getStringExtra(EXTRA_MODE)==MODE_WAKE;awaiting=false;stopped=false;if(!SpeechRecognizer.isRecognitionAvailable(this)){status("РАСПОЗНАВАНИЕ НЕДОСТУПНО","Нет системного сервиса речи");stopCapture()}else listen()}
  return START_STICKY
 }
 private fun listen(){
  if(stopped)return
  release()
  try { r=SpeechRecognizer.createSpeechRecognizer(this).also { s->
   s.setRecognitionListener(object:RecognitionListener{
    override fun onReadyForSpeech(p:Bundle?){status(if(wake&&!awaiting)"ОЖИДАЮ «ДЖАРВИС»" else "СЛУШАЮ","Голосовой сервис активен")}
    override fun onBeginningOfSpeech(){};override fun onRmsChanged(v:Float){};override fun onBufferReceived(b:ByteArray?){};override fun onEndOfSpeech(){};override fun onEvent(t:Int,p:Bundle?){}
    override fun onPartialResults(b:Bundle?){b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let{status("СЛУШАЮ",it.take(80))}}
    override fun onResults(b:Bundle?){handle(b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())}
    override fun onError(e:Int){release();if(e==SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)stopCapture() else h.postDelayed({listen()},if(e==SpeechRecognizer.ERROR_RECOGNIZER_BUSY)1600 else 900)}
   })
   val q=Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ru-RU");putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true);putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true);putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,3)}
   s.startListening(q)
  }}catch(_:Exception){h.postDelayed({listen()},1500)}
 }
 private fun handle(raw:String){
  release();if(stopped)return
  val p=raw.trim();if(p.isBlank()){h.postDelayed({listen()},400);return}
  if(wake&&!awaiting){
   val n=AppCommandParser.normalize(p);val i=n.indexOf("джарвис").takeIf{it>=0}?:n.indexOf("jarvis").takeIf{it>=0}
   if(i==null){h.postDelayed({listen()},250);return}
   val tail=n.substring(i+if(n.startsWith("jarvis",i))6 else 7).trim()
   if(tail.isBlank()){awaiting=true;status("ДЖАРВИС АКТИВИРОВАН","Слушаю команду");h.postDelayed({listen()},250);return}
   send(tail)
  }else{awaiting=false;send(p)}
  h.postDelayed({listen()},850)
 }
 private fun send(p:String){
  getSharedPreferences("jarvis_voice_queue", MODE_PRIVATE).edit()
   .putString("pending_command", p)
   .putLong("pending_since", System.currentTimeMillis())
   .apply()
  sendBroadcast(Intent(ACTION_COMMAND).setPackage(packageName).putExtra(EXTRA_TEXT,p))
  if (!MainActivity.isUiVisible) {
   val opened = JarvisVoiceInteractionService.requestCommandSession()
   if (!opened) status("КОМАНДА СОХРАНЕНА", "Открой J.A.R.V.I.S., чтобы выполнить: "+p.take(55))
  }
  status("КОМАНДА ПОЛУЧЕНА",p.take(90))
 }
 private fun status(t:String,d:String){sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_TITLE,t).putExtra(EXTRA_DETAIL,d));getSystemService(NotificationManager::class.java).notify(ID,notification(d))}
 private fun notification(d:String):Notification{
  val flags=PendingIntent.FLAG_UPDATE_CURRENT or if(Build.VERSION.SDK_INT>=23)PendingIntent.FLAG_IMMUTABLE else 0
  val stop=PendingIntent.getService(this,735,Intent(this,VoiceCaptureService::class.java).setAction(ACTION_STOP),flags)
  val open=PendingIntent.getActivity(this,736,Intent(this,MainActivity::class.java),flags)
  val b=if(Build.VERSION.SDK_INT>=26)Notification.Builder(this,CHANNEL) else Notification.Builder(this)
  return b.setSmallIcon(android.R.drawable.ic_btn_speak_now).setContentTitle("J.A.R.V.I.S. слушает").setContentText(d.take(100)).setContentIntent(open).setOngoing(true).addAction(android.R.drawable.ic_media_pause,"Остановить",stop).build()
 }
 private fun release(){try{r?.cancel();r?.destroy()}catch(_:Exception){};r=null}
 private fun stopCapture(){if(stopped)return;stopped=true;isRunning=false;h.removeCallbacksAndMessages(null);release();stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
 override fun onDestroy(){stopCapture();super.onDestroy()}
 override fun onBind(i:Intent?):IBinder?=null
}