// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Median Browser contributors

package com.xinyv.median;

/** Lightweight QR camera page backed by the WebView/provider BarcodeDetector when available. */
final class QrScannerPage {
    /**
     * Upper bound for every camera/decoder bootstrap step. Chromium's capture service can hang or
     * die without ever settling the promise, so the page has to give up on its own.
     */
    static final int INIT_TIMEOUT_MS = 4000;
    /** A non-operational BarcodeDetector can leave detect() pending forever; retry bounded frames. */
    static final int DECODE_TIMEOUT_MS = 1500;
    /** Known QR payload drawn to a canvas to prove the decoder backend actually works before capture. */
    static final String PROBE_VALUE = "MEDIAN-PROBE";
    static final String PROBE_MATRIX = "0000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000001111111010111011111110000000010000010010100100000100000000101110100011001011101000000001011101010100010111010000000010111010110010101110100000000100000101011001000001000000001111111010101011111110000000000000000111110000000000000000100010111011011111001000000001110010011111001111110000000001110010110101111101100000000011010011100001001101000000001100111101001101010000000000000000000110011110110000000000111111101000100001100000000001000001001011001100010000000010111010110101110100100000000101110100001100111111000000001011101000110010111000000000010000010000001110000100000000111111101110111011011000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000";

    private QrScannerPage() {}

    static String html(String token, boolean dark) {
        String background = dark ? "#111315" : "#f8f9fa";
        String card = dark ? "#23262a" : "#ffffff";
        String text = dark ? "#e8eaed" : "#202124";
        String muted = dark ? "#9aa0a6" : "#5f6368";
        return "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1,viewport-fit=cover'>"
                + "<style>*{box-sizing:border-box}body{margin:0;min-height:100vh;padding:24px 18px;background:" + background
                + ";color:" + text + ";font:15px/1.45 system-ui,sans-serif}main{max-width:520px;margin:auto}h1{font-size:25px;margin:10px 0 4px}.sub{color:"
                + muted + ";margin-bottom:18px}.camera{position:relative;overflow:hidden;aspect-ratio:1/1;border-radius:24px;background:#090a0b;box-shadow:0 10px 36px rgba(0,0,0,.24)}video{width:100%;height:100%;object-fit:cover}.frame{position:absolute;inset:19%;border:3px solid #8ab4f8;border-radius:22px;box-shadow:0 0 0 999px rgba(0,0,0,.22)}#status{min-height:48px;margin:16px 2px 8px;color:"
                + muted + "}.actions{display:grid;gap:10px}button{width:100%;border:0;border-radius:16px;padding:13px 16px;background:#1a73e8;color:#fff;font:600 15px system-ui,sans-serif}button.secondary{background:"
                + card + ";color:" + text + ";box-shadow:0 1px 4px rgba(0,0,0,.14)}[hidden]{display:none}</style></head><body><main><h1>扫描二维码</h1><div class=sub>对准二维码，识别后由你决定打开或复制</div><div class=camera id=cam><video id=v playsinline muted></video><div class=frame></div></div><div id=status>正在准备摄像头…</div><div class=actions><button id=grant class=secondary hidden>去系统设置授权</button><button id=system class=secondary>使用系统扫码应用</button><button id=cancel class=secondary>返回浏览器</button></div></main><script>"
                + "'use strict';var T=" + quote(token) + ",INIT_TIMEOUT=" + INIT_TIMEOUT_MS + ",DECODE_TIMEOUT=" + DECODE_TIMEOUT_MS
                + ",PROBE_VALUE=" + quote(PROBE_VALUE) + ",PROBE_MATRIX=" + quote(PROBE_MATRIX) + ",videoEl=document.getElementById('v'),camEl=document.getElementById('cam'),statusEl=document.getElementById('status'),grantBtn=document.getElementById('grant'),stream=null,stopped=false,starting=false,restart=false,last=0,initTimer=0;"
                + "function clearInit(){if(initTimer){clearTimeout(initTimer);initTimer=0;}}"
                // Every bootstrap await (device list, getUserMedia, video.play) goes through this:
                // a renderer that dies mid-capture never settles its promise, and the page must not
                // stay on "正在准备摄像头…" forever (upstream issue #53).
                + "function withTimeout(work,limit){return new Promise(function(resolve,reject){initTimer=setTimeout(function(){initTimer=0;var e=new Error('scanner-timeout');e.scannerTimeout=true;reject(e);},limit||INIT_TIMEOUT);work.then(function(v){clearInit();resolve(v);},function(e){clearInit();reject(e);});});}"
                // Page teardown (pagehide, tab switch, activity destroy) must drop the pending timer
                // as well as the capture tracks, otherwise the timeout fires into a dead document.
                + "function stop(){stopped=true;clearInit();if(stream)stream.getTracks().forEach(function(t){t.stop();});stream=null;videoEl.srcObject=null;}window.__medianStopScanner=stop;"
                + "function fail(message){starting=false;stop();camEl.hidden=true;statusEl.textContent=message;grantBtn.hidden=false;}"
                + "function hasVideoInput(list){for(var i=0;list&&i<list.length;i++){if(list[i]&&list[i].kind==='videoinput')return true;}return false;}"
                // A clear, known QR rendered to a canvas is the only reliable way to tell a working
                // decoder from a present-but-broken Play Services backend (detect() then resolves []).
                + "function qrProbeCanvas(){var n=29,box=10,canvas=document.createElement('canvas');canvas.width=n*box;canvas.height=n*box;var ctx=canvas.getContext('2d');ctx.fillStyle='#fff';ctx.fillRect(0,0,canvas.width,canvas.height);ctx.fillStyle='#000';for(var r=0;r<n;r++)for(var c=0;c<n;c++)if(PROBE_MATRIX.charAt(r*n+c)==='1')ctx.fillRect(c*box,r*box,box,box);return canvas;}"
                + "function send(value){stop();try{window.prompt(T,JSON.stringify(value));}catch(_){}}"
                + "document.getElementById('system').onclick=function(){send({external:true});};document.getElementById('cancel').onclick=function(){send({cancel:true});};grantBtn.onclick=function(){send({settings:true});};"
                + "window.addEventListener('pagehide',stop,{once:true});document.addEventListener('visibilitychange',function(){if(document.hidden)stop();else if(starting)restart=true;else start();});"
                + "async function start(){if(starting||stream||document.hidden)return;grantBtn.hidden=true;if(!('BarcodeDetector'in window)||typeof BarcodeDetector.getSupportedFormats!=='function'||!navigator.mediaDevices||!navigator.mediaDevices.getUserMedia){fail('当前系统 WebView 不提供内置二维码识别，请使用系统扫码应用。');return;}restart=false;starting=true;stopped=false;var devices=null,formats=null;"
                // A camera permission the user already refused can only be re-granted from settings, and
                // asking again re-raises the OS dialog whose dismissal tears the page down on some builds.
                // Report it instead of waiting on a promise that settles only after the dialog closes.
                + "var perm=null;try{perm=await withTimeout(navigator.permissions.query({name:'camera'}));}catch(_){perm=null;}if(stopped)return;if(perm&&perm.state==='denied'){fail('摄像头权限已被拒绝。请到系统设置里授权，或改用系统扫码应用。');return;}"
                // No camera at all (emulators, tablets without a sensor): asking for a stream kills the
                // renderer before any catch runs, so the device list decides first and nothing captures.
                + "try{devices=await withTimeout(navigator.mediaDevices.enumerateDevices());}catch(e){if(stopped)return;if(e&&e.scannerTimeout){fail('摄像头初始化超时。请改用系统扫码应用，或到系统设置里检查摄像头权限。');return;}devices=null;}if(stopped)return;if(devices&&!hasVideoInput(devices)){fail('本机没有可用的摄像头。请改用系统扫码应用，或到系统设置里检查摄像头权限。');return;}"
                // The decoder is not always usable even when BarcodeDetector exists: WebView backs it with
                // the Play Services barcode module, and when that module is missing every detect() call
                // retries the module load until the renderer dies (observed as an endless capture storm).
                // Ask for supported formats first so a broken backend never reaches the capture loop.
                + "try{formats=await withTimeout(BarcodeDetector.getSupportedFormats());}catch(e){if(stopped)return;if(e&&e.scannerTimeout){fail('二维码识别初始化超时。请改用系统扫码应用。');return;}formats=null;}if(stopped)return;if(formats&&formats.indexOf('qr_code')<0){fail('当前系统 WebView 不支持二维码识别，请使用系统扫码应用。');return;}"
                // Probe the decoder before opening the camera: a broken backend otherwise resolves every
                // detect() with [] while Chromium keeps retrying the missing module forever.
                + "var detector=null;try{detector=new BarcodeDetector({formats:['qr_code']});var probe=await withTimeout(detector.detect(qrProbeCanvas()),INIT_TIMEOUT);if(stopped)return;var probeOk=false;for(var pi=0;probe&&pi<probe.length;pi++)if(probe[pi]&&probe[pi].rawValue===PROBE_VALUE)probeOk=true;if(!probeOk){fail('当前系统 WebView 的二维码识别后端不可用，请使用系统扫码应用。');return;}}catch(e){if(stopped)return;fail(e&&e.scannerTimeout?'二维码识别初始化超时。请改用系统扫码应用。':'当前系统 WebView 的二维码识别后端不可用，请使用系统扫码应用。');return;}"
                + "try{var next=await withTimeout(navigator.mediaDevices.getUserMedia({audio:false,video:{facingMode:{ideal:'environment'},width:{ideal:1280},height:{ideal:1280}}}));if(stopped){next.getTracks().forEach(function(t){t.stop();});return;}stream=next;videoEl.srcObject=stream;await withTimeout(videoEl.play());camEl.hidden=false;statusEl.textContent='将二维码放入取景框';"
                // A decoder that keeps throwing must end the page in its failure state instead of
                // looping until the renderer is killed; five consecutive errors is well past a blip.
                + "var decodeErrors=0;async function scan(now){if(stopped)return;if(now-last<120){requestAnimationFrame(scan);return;}last=now;try{var codes=await withTimeout(detector.detect(videoEl),DECODE_TIMEOUT);if(stopped)return;decodeErrors=0;if(codes&&codes.length&&codes[0].rawValue){send({value:String(codes[0].rawValue)});return;}}catch(_){if(stopped)return;decodeErrors++;if(decodeErrors>=5){fail('二维码识别失败。请改用系统扫码应用。');return;}}if(!stopped)requestAnimationFrame(scan);}requestAnimationFrame(scan);"
                + "}catch(e){fail(e&&e.scannerTimeout?'摄像头初始化超时。请改用系统扫码应用，或到系统设置里检查摄像头权限。':'无法使用摄像头。请检查系统权限，或改用系统扫码应用。');}finally{starting=false;if(restart&&!document.hidden){restart=false;start();}}}window.__medianRestartScanner=start;start();</script></body></html>";
    }

    /**
     * Static failure page for a scanner view that must not start a capture at all: no camera, a camera
     * permission the user already refused, or a renderer process that died while capturing. It reuses
     * the same prompt token so the existing settings/external actions still work.
     */
    static String failureHtml(String token, boolean dark, String title, String detail) {
        String background = dark ? "#111315" : "#f8f9fa";
        String card = dark ? "#23262a" : "#ffffff";
        String text = dark ? "#e8eaed" : "#202124";
        String muted = dark ? "#9aa0a6" : "#5f6368";
        return "<!doctype html><html><head><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1,viewport-fit=cover'>"
                + "<style>*{box-sizing:border-box}body{margin:0;min-height:100vh;padding:24px 18px;background:" + background
                + ";color:" + text + ";font:15px/1.45 system-ui,sans-serif}main{max-width:520px;margin:auto}h1{font-size:25px;margin:10px 0 4px}"
                + "#status{margin:16px 2px 20px;color:" + muted + "}.actions{display:grid;gap:10px}button{width:100%;border:0;border-radius:16px;padding:13px 16px;"
                + "background:#1a73e8;color:#fff;font:600 15px system-ui,sans-serif}button.secondary{background:" + card + ";color:" + text
                + ";box-shadow:0 1px 4px rgba(0,0,0,.14)}</style></head><body><main><h1>" + escapeHtml(title) + "</h1><div id=status>"
                + escapeHtml(detail) + "</div><div class=actions><button id=grant>去系统设置授权</button>"
                + "<button id=system class=secondary>使用系统扫码应用</button><button id=cancel class=secondary>返回浏览器</button></div></main><script>"
                + "'use strict';var T=" + quote(token) + ";function send(v){try{window.prompt(T,JSON.stringify(v));}catch(_){}}"
                + "document.getElementById('grant').onclick=function(){send({settings:true});};"
                + "document.getElementById('system').onclick=function(){send({external:true});};"
                + "document.getElementById('cancel').onclick=function(){send({cancel:true});};</script></body></html>";
    }

    /** Failure copy comes from the host, so it is escaped before it becomes page text. */
    private static String escapeHtml(String value) {
        String input = value == null ? "" : value;
        StringBuilder out = new StringBuilder(input.length() + 8);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '<') out.append("&lt;");
            else if (c == '>') out.append("&gt;");
            else if (c == '&') out.append("&amp;");
            else if (c == '"') out.append("&quot;");
            else out.append(c);
        }
        return out.toString();
    }

    private static String quote(String value) {
        String input = value == null ? "" : value;
        StringBuilder out = new StringBuilder(input.length() + 2).append('"');
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c == '\n') out.append("\\n");
            else if (c == '\r') out.append("\\r");
            else if (c == '\t') out.append("\\t");
            else if (c < 0x20 || c == '\u2028' || c == '\u2029') {
                String hex = Integer.toHexString(c);
                out.append("\\u");
                for (int pad = hex.length(); pad < 4; pad++) out.append('0');
                out.append(hex);
            } else out.append(c);
        }
        return out.append('"').toString();
    }
}
