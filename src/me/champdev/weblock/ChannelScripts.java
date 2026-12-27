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
    private static final String VISIBLE = "function visible(e){return e&&!e.disabled&&" +
        "!e.closest('[hidden],[aria-hidden=true]')&&e.getClientRects().length&&" +
        "getComputedStyle(e).visibility!=='hidden';}";
    private final String scan, structure, access, interaction, documentType, detail;

    ChannelScripts(AssetManager assets) throws IOException {
        String core = read(assets, "discovery.js") + "\n" + read(assets, "discovery-classify.js") + "\n";
        documentType = core + ";UVDiscoveryCore.documentType()";
        access = core + ";UVDiscoveryCore.accessBarrier()";
        scan = "if(!window.UVDiscovery||!UVDiscovery.scan){\n" + core
            + read(assets, "discovery-metadata.js") + "\n" + read(assets, "discovery-jsonld.js") + "\n"
            + read(assets, "discovery-scan.js") + "\n}\n";
        structure = core + read(assets, "discovery-structure.js");
        detail = scan + structure + "\n" + read(assets, "discovery-detail.js") + "\n";
        interaction = ";if(window.UVInteraction)UVInteraction.stop();\n" + core + read(assets, "interaction.js");
    }

    String scan(String cursor) {
        String token = cursor == null ? "null" : JSONObject.quote(cursor);
        return (cursor == null ? scan : "") + ";(function(){try{return JSON.stringify(UVDiscovery.scanBatch({cursor:" + token
            + ",scope:'listing'}));}catch(e){return JSON.stringify({url:location.href,items:[],errors:[String(e)]});}})()";
    }

    String scanDetail(String cursor, boolean relatedOnly, boolean linkedResults) {
        String token = cursor == null ? "null" : JSONObject.quote(cursor);
        return (cursor == null ? detail : "") + ";JSON.stringify(UVDiscovery.scanDetail({cursor:" + token
            + ",relatedOnly:" + relatedOnly + ",linkedResults:" + linkedResults + "}))";
    }

    String structure(boolean probe) {
        return structure + ";JSON.stringify(UVDiscovery.scanStructure({probe:" + probe + "}))";
    }

    String observeStart() { return interaction + ";UVInteraction.start();"; }

    String observeState() { return "window.UVInteraction&&JSON.stringify(UVInteraction.state())"; }

    String documentType() { return documentType; }

    /** Reads the page's own adult rating (meta rating=adult, RTA label); "adult" or "". */
    String adultMark() {
        return "(function(){try{var m=document.querySelector('meta[name=rating i],meta[name=RTA i]');" +
            "var v=m?(m.getAttribute('content')||''):'';" +
            "if(/(?:^|\\b)adult(?:\\b|$)|RTA-5042-1996-1400-1577-RTA/i.test(v))return 'adult';" +
            "var h=document.documentElement?document.documentElement.innerHTML:'';" +
            "return h.indexOf('RTA-5042-1996-1400-1577-RTA')>=0?'adult':'';" +
            "}catch(e){return '';}})()";
    }

    String access() { return access; }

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
        StringBuilder chain = new StringBuilder("(function(){var el=null;").append(VISIBLE);
        for (String expression : expressions) {
            chain.append("if(!visible(el)){el=").append(expression).append(";}");
        }
        chain.append("if(!visible(el)){return JSON.stringify({found:false});}");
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
                "if(visible(e)&&(e.getAttribute('aria-label')===n||e.getAttribute('name')===n||" +
                "(e.tagName==='A'||e.tagName==='BUTTON'||e.tagName==='LABEL')&&" +
                "String(e.textContent||'').trim().slice(0,120)===n))return e;}return null;})()";
        }
        if (candidate.href != null) {
            String href = JSONObject.quote(candidate.href);
            return "(function(){var h=" + href + ";var all=document.querySelectorAll('a[href]');" +
                "for(var i=0;i<all.length;i++){var e=all[i];" +
                "if(visible(e)&&(e.href===h||e.getAttribute('href')===h))return e;}return null;})()";
        }
        if (candidate.selector != null) {
            return "(function(){for(var node of document.querySelectorAll(" + JSONObject.quote(candidate.selector) +
                ")){if(visible(node))return node;}return null;})()";
        }
        return null;
    }

    private static String actionBody(ChannelData.Interaction interaction, String input) {
        if (interaction == ChannelData.Interaction.CLICK || interaction == ChannelData.Interaction.TOGGLE) {
            return "el.click();";
        }
        if (interaction == ChannelData.Interaction.SCROLL) {
            return "if(el.scrollIntoView)el.scrollIntoView({block:'end'});";
        }
        if (interaction == ChannelData.Interaction.SELECT) {
            String value = JSONObject.quote(input == null ? "" : input);
            return "if(el.tagName==='SELECT'){var next=Array.from(el.options).find(function(o){" +
                "return o.value===" + value + ";});" +
                "if(!next){return JSON.stringify({found:false});}" +
                "el.value=next.value;el.dispatchEvent(new Event('input',{bubbles:true}));" +
                "el.dispatchEvent(new Event('change',{bubbles:true}));}else{el.click();}";
        }
        String value = input == null ? JSONObject.quote("") : JSONObject.quote(input);
        return "var value=" + value + ";" +
            "var proto=(typeof HTMLTextAreaElement!=='undefined'&&el instanceof HTMLTextAreaElement)" +
            "?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;" +
            "var setter=Object.getOwnPropertyDescriptor(proto,'value');" +
            "if(setter&&setter.set){setter.set.call(el,value);}else{el.value=value;}" +
            "el.focus&&el.focus();" +
            "el.dispatchEvent(new Event('input',{bubbles:true}));" +
            "el.dispatchEvent(new Event('change',{bubbles:true}));" +
            "if(el.form){var form=el.form;" +
            "var submitter=Array.from(form.elements).find(function(e){" +
            "return visible(e)&&(e.type==='submit'||e.type==='image');});" +
            "if(submitter)form.requestSubmit(submitter);else form.requestSubmit();" +
            "}else{var scope=el.closest('form,[role=search],.search-form,.search-bar,.searchbar,.search-box,[class*=search i]');" +
            "var btn=scope&&Array.from(scope.querySelectorAll('button[type=submit],input[type=submit],a[onclick],a.button,button[type=button]'))" +
            ".find(function(b){return b!==el&&visible(b);});" +
            "if(btn){btn.click();}else{" +
            "var enter={key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true,cancelable:true};" +
            "el.dispatchEvent(new KeyboardEvent('keydown',enter));" +
            "el.dispatchEvent(new KeyboardEvent('keypress',enter));" +
            "el.dispatchEvent(new KeyboardEvent('keyup',enter));}}";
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
