package me.champdev.weblock;

import android.content.res.AssetManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Builds the fixed browser scripts; site text only enters through JSON-quoted locator values. */
final class ChannelScripts {
    private static final int MAX_ASSET_BYTES = 2 * 1024 * 1024;
    private final String scan, structure;

    ChannelScripts(AssetManager assets) throws IOException {
        scan = read(assets, "discovery.js") + "\n" + read(assets, "discovery-metadata.js")
            + ";(function(){try{return JSON.stringify(UVDiscovery.scan({}));}" +
            "catch(e){return JSON.stringify({url:location.href,items:[],errors:[String(e)]});}})()";
        structure = read(assets, "discovery.js") + "\n" + read(assets, "discovery-structure.js")
            + ";(function(){try{return JSON.stringify(UVDiscovery.scanStructure({}));}" +
            "catch(e){return JSON.stringify({url:location.href,errors:[String(e)]});}})()";
    }

    String scan() { return scan; }

    String structure() { return structure; }

    /** Starts the site's own player without a real tap; muted playback is allowed by WebView. */
    String activatePlayer() {
        return "(function(){try{var v=document.querySelector('video');if(v){" +
            "try{v.muted=true;}catch(e){}" +
            "var p=v.play&&v.play();if(p&&p.catch)p.catch(function(){});}" +
            "window.postMessage({fp:'play'},'*');" +
            "var sels=['.vjs-big-play-button','button[aria-label*=play i]','button[title*=play i]'," +
            "'[role=button][aria-label*=play i]','[class*=play-button i]'];" +
            "for(var i=0;i<sels.length;i++){" +
            "var b=document.querySelector(sels[i]);if(b){try{b.click();}catch(e){}}}" +
            "return JSON.stringify({ok:true});}catch(e){return JSON.stringify({ok:false});}})()";
    }

    /** One operation, one click/input; returns {found:boolean}. */
    String action(ChannelData.Operation operation, String input) {
        if (operation == null || operation.locator == null) return null;
        List<String> expressions = new ArrayList<>();
        for (ChannelData.Candidate candidate : operation.locator.candidates) {
            String expression = expression(candidate);
            if (expression != null) expressions.add(expression);
        }
        if (expressions.isEmpty()) return null;
        StringBuilder chain = new StringBuilder("(function(){var el=null;");
        for (int index = 0; index < expressions.size(); index++) {
            if (index > 0) chain.append("if(!el){");
            chain.append("el=").append(expressions.get(index)).append(';');
            if (index > 0) chain.append('}');
        }
        chain.append("if(!el){return JSON.stringify({found:false});}");
        chain.append(actionBody(operation.interaction, input != null ? input : operation.value));
        chain.append("return JSON.stringify({found:true});})()");
        return chain.toString();
    }

    private static String expression(ChannelData.Candidate candidate) {
        if (candidate.id != null) {
            return "document.getElementById(" + JSONObject.quote(candidate.id) + ")";
        }
        if (candidate.name != null) {
            String name = JSONObject.quote(candidate.name);
            return "(function(){var n=" + name + ";var all=document.querySelectorAll(" +
                "'[aria-label],[name],a,button,label');for(var i=0;i<all.length;i++){var e=all[i];" +
                "if(e.getAttribute('aria-label')===n||e.getAttribute('name')===n||" +
                "(e.tagName==='A'||e.tagName==='BUTTON'||e.tagName==='LABEL')&&" +
                "String(e.textContent||'').trim().slice(0,120)===n)" +
                "return e;}return null;})()";
        }
        if (candidate.href != null) {
            String href = JSONObject.quote(candidate.href);
            return "(function(){var h=" + href + ";var all=document.querySelectorAll('a[href]');" +
                "for(var i=0;i<all.length;i++){var e=all[i];" +
                "if(e.href===h||e.getAttribute('href')===h)return e;}return null;})()";
        }
        if (candidate.structuralSignature != null) {
            String signature = JSONObject.quote(candidate.structuralSignature);
            String tag = candidate.structuralSignature.replaceAll("\\[.*$", "");
            tag = tag.substring(tag.lastIndexOf('>') + 1).replaceAll("[^a-z0-9-]", "");
            if (tag.isEmpty()) tag = "*";
            return "(function(){var want=" + signature + ";var all=document.querySelectorAll(" +
                JSONObject.quote(tag) + ");for(var i=0;i<all.length;i++){try{" +
                "if(window.UVDiscoveryCore&&UVDiscoveryCore.signature(all[i])===want)return all[i];" +
                "}catch(e){}}return null;})()";
        }
        return null;
    }

    private static String actionBody(ChannelData.Interaction interaction, String input) {
        if (interaction == ChannelData.Interaction.CLICK || interaction == ChannelData.Interaction.TOGGLE) {
            return "el.click();";
        }
        if (interaction == ChannelData.Interaction.SCROLL) {
            return "if(el.scrollIntoView)el.scrollIntoView({block:'center'});";
        }
        if (interaction == ChannelData.Interaction.SELECT) {
            String value = input == null ? "" : JSONObject.quote(input);
            return "if(el.tagName==='SELECT'){var options=el.options||[];" +
                "var next=null;if(" + value + "){for(var i=0;i<options.length;i++){" +
                "if(options[i].value===" + value + "||String(options[i].text).trim()===" + value + ")" +
                "next=options[i];}}else{next=options[Math.min(el.selectedIndex+1,options.length-1)];}" +
                "if(next){el.value=next.value;el.dispatchEvent(new Event('input',{bubbles:true}));" +
                "el.dispatchEvent(new Event('change',{bubbles:true}));}}else{el.click();}";
        }
        String value = input == null ? JSONObject.quote("") : JSONObject.quote(input);
        return "var value=" + value + ";" +
            "var proto=(typeof HTMLTextAreaElement!=='undefined'&&el instanceof HTMLTextAreaElement)" +
            "?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;" +
            "var setter=Object.getOwnPropertyDescriptor(proto,'value');" +
            "if(setter&&setter.set){setter.set.call(el,value);}else{el.value=value;}" +
            "el.dispatchEvent(new Event('input',{bubbles:true}));" +
            "el.dispatchEvent(new Event('change',{bubbles:true}));" +
            "var scope=el.form||el.closest('[role=search],header,form')||document;" +
            "var btn=scope.querySelector('button[type=submit],input[type=submit]," +
            "button[aria-label*=search i],button[class*=search i],[role=button][aria-label*=search i]');" +
            "if(btn&&btn!==el){btn.click();}" +
            "var ev=function(t){return new KeyboardEvent(t,{key:'Enter',code:'Enter',keyCode:13,which:13," +
            "charCode:13,bubbles:true,cancelable:true});};" +
            "el.dispatchEvent(ev('keydown'));el.dispatchEvent(ev('keypress'));el.dispatchEvent(ev('keyup'));" +
            "if(el.form&&typeof el.form.requestSubmit==='function'){el.form.requestSubmit();}" +
            "else if(el.form){el.form.submit();}";
    }

    private static String read(AssetManager assets, String name) throws IOException {
        try (InputStream in = assets.open(name); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (out.size() + read > MAX_ASSET_BYTES) throw new IOException(name + " is too large");
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }
}
