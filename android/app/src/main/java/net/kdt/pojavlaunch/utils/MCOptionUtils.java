package net.kdt.pojavlaunch.utils;
import static org.lwjgl.glfw.CallbackBridge.windowHeight;
import static org.lwjgl.glfw.CallbackBridge.windowWidth;

import android.os.Build;
import android.os.FileObserver;
import android.util.Log;

import androidx.annotation.Nullable;

import net.kdt.pojavlaunch.Tools;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;

public class MCOptionUtils {
    private static final HashMap<String,String> sParameterMap = new HashMap<>();
    private static final ArrayList<WeakReference<MCOptionListener>> sOptionListeners = new ArrayList<>();
    private static FileObserver sFileObserver;
    /** volatile：主线程写、FileObserver 线程在 onEvent 里经 load() 读，否则可能读到旧目录。 */
    private static volatile String sOptionFolderPath = null;
    public interface MCOptionListener {
        /** Called when an option is changed. Don't know which one though */
        void onOptionChanged();
    }


    public static void load(){
        load(sOptionFolderPath == null
                ? Tools.DIR_GAME_NEW
                : sOptionFolderPath);
    }

    public static void load(@Nullable String folderPath) {
        // 未进游戏（Tools.DIR_GAME_NEW 还没赋值）时调用过一次就会把 sOptionFolderPath
        // 钉成 "null"，之后 save() 会把 options.txt 写到相对路径 "null/" 下。
        if (folderPath == null) {
            Log.w(Tools.APP_NAME, "MCOptionUtils.load: 游戏目录未知，跳过");
            return;
        }
        File optionFile = new File(folderPath + "/options.txt");
        if(!optionFile.exists()) {
            try { // Needed for new instances I guess  :think:
                optionFile.createNewFile();
            } catch (IOException e) { e.printStackTrace(); }
        }

        if(sFileObserver == null || !Objects.equals(sOptionFolderPath, folderPath)){
            // 换实例（目录变了）时旧的 FileObserver 必须停掉，否则每个实例泄漏一个
            // inotify 监听线程，且它会继续往 sParameterMap 里灌旧实例的 options.txt。
            stopFileObserver();
            sOptionFolderPath = folderPath;
            setupFileObserver();
        }
        sOptionFolderPath = folderPath; // Yeah I know, it may be redundant

        // 先在局部 map 里解析完再整体替换：FileObserver 线程会在游戏写文件时触发 load()，
        // 原来的「先 clear 再逐行 put」会让主线程读到半份 options（甚至空值），
        // getMcScale() 拿到空字符串就会 NumberFormatException。
        HashMap<String,String> parsedMap = new HashMap<>();
        try (BufferedReader reader = new BufferedReader(new FileReader(optionFile))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int firstColonIndex = line.indexOf(':');
                if(firstColonIndex < 0) {
                    Log.w(Tools.APP_NAME, "No colon on line \""+line+"\", skipping");
                    continue;
                }
                parsedMap.put(line.substring(0,firstColonIndex), line.substring(firstColonIndex+1));
            }
        } catch (IOException e) {
            Log.w(Tools.APP_NAME, "Could not load options.txt", e);
        }

        synchronized (sParameterMap) {
            sParameterMap.clear();
            sParameterMap.putAll(parsedMap);
        }
    }

    public static void set(String key, String value) {
        synchronized (sParameterMap) {
            sParameterMap.put(key,value);
        }
    }

    /** Set an array of String, instead of a simple value. Not supported on all options */
    public static void set(String key, List<String> values){
        synchronized (sParameterMap) {
            sParameterMap.put(key, values.toString());
        }
    }

    public static String get(String key){
        synchronized (sParameterMap) {
            return sParameterMap.get(key);
        }
    }

    /** @return A list of values from an array stored as a string */
    public static List<String> getAsList(String key){
        String value = get(key);

        // Fallback if the value doesn't exist
        if (value == null) return new ArrayList<>();

        // Remove the edges
        value = value.replace("[", "").replace("]", "");
        if (value.isEmpty()) return new ArrayList<>();

        return Arrays.asList(value.split(","));
    }

    public static void save() {
        // 没 load 过就没有目录/监听器：原来会 NPE（sFileObserver 为 null）或写到 "null/options.txt"
        if (sOptionFolderPath == null) {
            Log.w(Tools.APP_NAME, "MCOptionUtils.save 在 load 之前被调用，跳过");
            return;
        }
        StringBuilder result = new StringBuilder();
        // 与 load()/set() 共用同一把锁：FileObserver 线程可能正在整体替换 map
        synchronized (sParameterMap) {
            for(String key : sParameterMap.keySet())
                result.append(key)
                        .append(':')
                        .append(sParameterMap.get(key))
                        .append('\n');
        }

        FileObserver observer = sFileObserver;
        try {
            if (observer != null) observer.stopWatching();
            Tools.write(sOptionFolderPath + "/options.txt", result.toString());
        } catch (IOException e) {
            Log.w(Tools.APP_NAME, "Could not save options.txt", e);
        } finally {
            if (observer != null) observer.startWatching();
        }
    }

    /** @return The stored Minecraft GUI scale, also auto-computed if on auto-mode or improper setting */
    public static int getMcScale() {
        String str = MCOptionUtils.get("guiScale");
        int guiScale = 0;
        if (str != null) {
            // options.txt 可能正被游戏写（FileObserver 回调里 load 到截断的 "guiScale:"），
            // 或来自其它版本/模组；解析失败不能把调用线程（含 FileObserver 线程）打死
            try {
                guiScale = Integer.parseInt(str.trim());
            } catch (NumberFormatException e) {
                Log.w(Tools.APP_NAME, "options.txt 里 guiScale 非法：\"" + str + "\"，按自动处理");
                guiScale = 0;
            }
        }

        int scale = Math.max(Math.min(windowWidth / 320, windowHeight / 240), 1);
        if(scale < guiScale || guiScale == 0){
            guiScale = scale;
        }

        return guiScale;
    }

    /** Add a file observer to reload options on file change
     * Listeners get notified of the change */
    private static void setupFileObserver(){
        stopFileObserver();
        if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q){
            sFileObserver = new FileObserver(new File(sOptionFolderPath + "/options.txt"), FileObserver.MODIFY) {
                @Override
                public void onEvent(int i, @Nullable String s) {
                    MCOptionUtils.load();
                    notifyListeners();
                }
            };
        }else{
            sFileObserver = new FileObserver(sOptionFolderPath + "/options.txt", FileObserver.MODIFY) {
                @Override
                public void onEvent(int i, @Nullable String s) {
                    MCOptionUtils.load();
                    notifyListeners();
                }
            };
        }

        sFileObserver.startWatching();
    }

    /** 停掉并丢弃当前监听器（切实例 / 重复初始化时必须先停，否则泄漏 inotify 线程） */
    private static void stopFileObserver() {
        FileObserver observer = sFileObserver;
        sFileObserver = null;
        if (observer == null) return;
        try {
            observer.stopWatching();
        } catch (Throwable t) {
            Log.w(Tools.APP_NAME, "停止 options.txt 监听失败", t);
        }
    }

    /** Notify the option listeners */
    public static void notifyListeners(){
        // 监听器在 FileObserver 线程上回调，而 add/remove 在主线程 —— 直接遍历会被
        // ConcurrentModificationException 打断进程，先复制一份再回调（且不持锁回调）。
        ArrayList<WeakReference<MCOptionListener>> snapshot;
        synchronized (sOptionListeners) {
            snapshot = new ArrayList<>(sOptionListeners);
            Iterator<WeakReference<MCOptionListener>> iterator = sOptionListeners.iterator();
            while (iterator.hasNext()) {
                if (iterator.next().get() == null) iterator.remove();
            }
        }
        for(WeakReference<MCOptionListener> weakReference : snapshot){
            MCOptionListener optionListener = weakReference.get();
            if(optionListener == null) continue;

            optionListener.onOptionChanged();
        }
    }

    /** Add an option listener, notice how we don't have a reference to it */
    public static void addMCOptionListener(MCOptionListener listener){
        synchronized (sOptionListeners) {
            sOptionListeners.add(new WeakReference<>(listener));
        }
    }

    /** Remove a listener from existence, or at least, its reference here */
    public static void removeMCOptionListener(MCOptionListener listener){
        synchronized (sOptionListeners) {
            for(WeakReference<MCOptionListener> weakReference : sOptionListeners){
                MCOptionListener optionListener = weakReference.get();
                if(optionListener == null) continue;
                if(optionListener == listener){
                    sOptionListeners.remove(weakReference);
                    return;
                }
            }
        }
    }

}
