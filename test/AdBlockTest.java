// AdBlock keeps the blocklist as sorted hashes: same answers as a set of host names. Optional argument: a real blocklist.txt.
// SDK=~/Library/Android/sdk; javac -implicit:none -cp $SDK/platforms/android-34/android.jar -sourcepath test/stubs -d /tmp/adblock src/me/champdev/weblock/AdBlock.java test/AdBlockTest.java && java -cp /tmp/adblock me.champdev.weblock.AdBlockTest [blocklist.txt]
package me.champdev.weblock;

import java.io.*;
import java.nio.charset.StandardCharsets;

public class AdBlockTest {
    public static void main(String[] a) throws Exception {
        String list = "# comment\nads.example.com\n\ntracker.net\nads.example.com\n  Pop.Example.org  \n";
        AdBlock.Hashes h = new AdBlock.Hashes();
        ByteArrayOutputStream echo = new ByteArrayOutputStream();
        AdBlock.read(new ByteArrayInputStream(list.getBytes(StandardCharsets.UTF_8)), h, echo);
        AdBlock.hosts = h.sorted();
        check(AdBlock.hosts.length == 3, "duplicates dropped: " + AdBlock.hosts.length);
        check(AdBlock.blocked("ads.example.com"), "exact host");
        check(AdBlock.blocked("x.y.tracker.net"), "subdomain of a listed domain");
        check(!AdBlock.blocked("example.com"), "the parent of a listed host is not blocked");
        check(!AdBlock.blocked("tracker.network"), "a longer name is not blocked");
        check(!AdBlock.blocked(null), "null host");
        check(echo.toString("UTF-8").equals("ads.example.com\ntracker.net\nads.example.com\nPop.Example.org\n"), "echo keeps the lines");
        if (a.length > 0) {
            java.util.Set<String> set = new java.util.HashSet<>();
            try (BufferedReader r = new BufferedReader(new FileReader(a[0]))) {
                for (String l; (l = r.readLine()) != null; ) { l = l.trim(); if (!l.isEmpty() && l.charAt(0) != '#') set.add(l); }
            }
            AdBlock.Hashes g = new AdBlock.Hashes();
            AdBlock.read(new FileInputStream(a[0]), g, null);
            AdBlock.hosts = g.sorted();
            check(AdBlock.hosts.length == set.size(), "hash count " + AdBlock.hosts.length + " = set " + set.size());
            for (String s : set) check(AdBlock.blocked(s), "listed host blocked: " + s);
            for (String s : new String[]{"google.com", "github.com", "wikipedia.org", "image.tmdb.org", "raw.githubusercontent.com"}) check(set.contains(s) || !AdBlock.blocked(s), s + " blocked by a clash");
            System.out.println(set.size() + " hosts, " + AdBlock.hosts.length * 8 / 1024 + " KB as hashes");
        }
        System.out.println("AdBlock test passed");
    }

    static void check(boolean ok, String what) {
        if (!ok) { System.out.println("FAIL: " + what); System.exit(1); }
    }
}
