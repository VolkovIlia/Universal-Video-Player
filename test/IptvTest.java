// Tests Iptv's category folding. From the project folder, after build.sh (R.java in build/):
// javac -cp $SDK/platforms/android-34/android.jar:$(ls libs/*.jar | tr "\n" :)json.jar -sourcepath src:build -d /tmp/iptv src/me/champdev/weblock/Iptv.java test/IptvTest.java && java -cp /tmp/iptv:json.jar:$SDK/platforms/android-34/android.jar me.champdev.weblock.IptvTest
package me.champdev.weblock;

public class IptvTest {
    public static void main(String[] a) {
        String got = String.join(",", Iptv.merged(new String[]{"Animation", "Kids", "Family"})) + "|" + String.join(",", Iptv.merged(new String[]{"General", "Entertainment"}))
            + "|" + String.join(",", Iptv.merged(new String[]{"Undefined"})) + "|" + String.join(",", Iptv.merged(new String[]{"Sports", "news"})) + "|" + String.join(",", Iptv.merged(new String[]{" "}));
        String want = "Kids|Entertainment|Other|Sports,News|Other";
        // A channel that is a web page; the 18+ tab's live / video split and row names
        StringBuilder g = new StringBuilder();
        for (String u : new String[]{"https://oxax.tv/playboy-tv.html", "https://x.example/a.HTM?k=1", "https://x.example/live/index.m3u8", "https://x.example/page.html.m3u8"}) {
            Iptv.Channel c = new Iptv.Channel();
            c.url = u;
            g.append(Iptv.page(c) ? 'P' : 's');
        }
        String[][] rows = {{"SIN CENSURA", "x"}, {"uncensored", "x"}, {"CENSURA", "x"}, {"ASIATICO", "x"}, {"PORN", "[Brazzers] Scene"}, {"PORN", "No studio"}, {"DAHLIA", "x"}, {"ADULTO", "x"}, {"Mature", "x"}};
        for (String[] r : rows) {
            Iptv.Channel c = new Iptv.Channel();
            c.group = r[0];
            c.name = r[1];
            g.append('|').append(Iptv.adultLive(c) ? "live" : Iptv.adultRow(c));
        }
        got += "#" + g;
        want += "#PPss|Uncensored JAV|Uncensored JAV|JAV|Asian|Brazzers||DAHLIA|live|live";
        System.out.println(got.equals(want) ? "iptv tests passed" : "FAIL got " + got + " want " + want);
        System.exit(got.equals(want) ? 0 : 1);
    }
}
