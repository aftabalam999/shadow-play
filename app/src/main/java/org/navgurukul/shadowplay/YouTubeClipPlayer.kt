package org.navgurukul.shadowplay

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Plays one part of a YouTube video with YouTube's own embedded player (the IFrame Player API)
 * inside a WebView. The video is streamed by YouTube each time; nothing is downloaded or kept.
 */
class ClipPlayer {
    internal var web: WebView? = null

    /**
     * Plays the video from [startMs] and stops at [endMs]. Safe to call again to replay.
     * With [muted] the picture and YouTube's subtitles play with no sound, so a player can speak the lines.
     */
    fun play(videoId: String, startMs: Long, endMs: Long, muted: Boolean = false) {
        web?.evaluateJavascript("playClip('$videoId', ${startMs / 1000.0}, ${endMs / 1000.0}, $muted)", null)
    }

    fun stop() {
        web?.evaluateJavascript("stopClip()", null)
    }
}

private fun playerPage(origin: String) = """
<!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{width:100%;height:100%}</style></head>
<body><div id="p"></div>
<script>
var player=null, loadedId=null, beginAt=0, wantMuted=false, started=false, ready=false, pending=null, endAt=0, watching=false, waitTimer=null;
// Subtitles are the script the player reads from, so they are switched on through the player
// itself as well as by the start-up setting, which some phones ignore for auto-made subtitles.
var ccAt=0;
function forceCaptions(){
  var now=Date.now(); if(now-ccAt<1200)return; ccAt=now;
  try{player.loadModule('captions');}catch(x){}
  try{player.setOption('captions','track',{languageCode:'en'});}catch(x){}
  try{player.setOption('captions','fontSize',3);}catch(x){}
}
function fail(code){loadedId=null;watching=false;pending=null;clearTimeout(waitTimer);Host.error(code);}
function onYouTubeIframeAPIReady(){
  player=new YT.Player('p',{width:'100%',height:'100%',
    playerVars:{playsinline:1,controls:0,rel:0,origin:'$origin',cc_load_policy:1,cc_lang_pref:'en',hl:'en',iv_load_policy:3},
    events:{onReady:function(){ready=true;clearTimeout(waitTimer);if(pending){var c=pending;pending=null;playClip(c[0],c[1],c[2],c[3]);}},
            onApiChange:function(){forceCaptions();},
            onStateChange:function(e){if(e.data===1)forceCaptions();if(e.data===0&&watching){watching=false;Host.ended();}},
            onError:function(e){fail(e.data);}}});
}
function playClip(id,start,end,muted){
  if(!ready){
    // The player is still loading: keep the request, and give up after 15 seconds with no internet.
    pending=[id,start,end,muted];clearTimeout(waitTimer);
    waitTimer=setTimeout(function(){if(!ready)fail(-1);},15000);
    return;
  }
  // YouTube shows its title over the picture for a moment whenever playback starts. So the video
  // starts a little early with no sound, and the scene itself begins once the picture is clear.
  var lead=Math.min(4,start);
  beginAt=start;endAt=end;wantMuted=muted;started=false;watching=true;
  player.mute();
  start=start-lead;
  // Replaying the video that is already loaded jumps back inside it, so YouTube does not
  // cover the first words with its title again.
  if(loadedId===id){player.seekTo(start,true);player.playVideo();}
  else{loadedId=id;player.loadVideoById({videoId:id,startSeconds:start});}
}
function stopClip(){watching=false;pending=null;clearTimeout(waitTimer);if(ready)player.pauseVideo();}
var resumeAt=0;
setInterval(function(){
  // When the phone starts listening to the player it takes the sound channel and the video gets
  // paused. The silent scene has no sound to give up, so it is started again.
  if(watching&&ready&&wantMuted&&player.getPlayerState()===2&&Date.now()-resumeAt>400){resumeAt=Date.now();player.playVideo();}
  if(watching&&ready&&player.getPlayerState()===1){
    var t=player.getCurrentTime();
    if(!started&&t>=beginAt-0.05){started=true;ccAt=0;forceCaptions();if(!wantMuted)player.unMute();Host.started();}
    if(t>=endAt){watching=false;player.pauseVideo();Host.ended();}
  }
},50);
function loadApi(){
  var t=document.createElement('script');t.src='https://www.youtube.com/iframe_api';
  t.onerror=function(){document.head.removeChild(t);setTimeout(loadApi,3000);};
  document.head.appendChild(t);
}
loadApi();
</script></body></html>
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeClipPlayer(
    player: ClipPlayer,
    onStarted: () -> Unit,
    onEnded: () -> Unit,
    onError: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val began = rememberUpdatedState(onStarted)
    val ended = rememberUpdatedState(onEnded)
    val failed = rememberUpdatedState(onError)
    val web = remember {
        val main = Handler(Looper.getMainLooper())
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
            addJavascriptInterface(object {
                @JavascriptInterface fun started() { main.post { began.value() } }
                @JavascriptInterface fun ended() { main.post { ended.value() } }
                @JavascriptInterface fun error(code: Int) { main.post { failed.value(code) } }
            }, "Host")
            // YouTube refuses embeds that send no referrer, so the page gets the app's own origin.
            val origin = "https://${context.packageName}"
            loadDataWithBaseURL(origin, playerPage(origin), "text/html", "utf-8", null)
        }
    }
    DisposableEffect(web) {
        player.web = web
        onDispose {
            player.web = null
            web.destroy()
        }
    }
    AndroidView(factory = { web }, modifier = modifier.fillMaxWidth().aspectRatio(16f / 9f))
}
