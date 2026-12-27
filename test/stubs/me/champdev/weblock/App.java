package me.champdev.weblock;

final class App {
    static final android.os.Handler main = new android.os.Handler();
    static final java.util.concurrent.Executor io = Runnable::run;
    static android.content.Context app;   // null: tests only call code that does not need them
    static android.content.SharedPreferences prefs;
}
