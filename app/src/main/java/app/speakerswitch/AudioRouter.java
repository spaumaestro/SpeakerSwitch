package app.speakerswitch;

import android.media.AudioAttributes;
import android.os.IBinder;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import rikka.shizuku.ShizukuBinderWrapper;
import rikka.shizuku.SystemServiceHelper;

/**
 * Forces the "media" audio strategy to the built-in speaker (or clears that override)
 * by calling the system IAudioService through Shizuku (shell privileges).
 */
public final class AudioRouter {
    private static final int ROLE_OUTPUT = 2;          // AudioDeviceAttributes.ROLE_OUTPUT
    private static final int TYPE_BUILTIN_SPEAKER = 2; // AudioDeviceInfo.TYPE_BUILTIN_SPEAKER

    private AudioRouter() {}

    private static Object audioService() throws Exception {
        IBinder binder = SystemServiceHelper.getSystemService("audio");
        if (binder == null) throw new IllegalStateException("Audio service binder not available");
        IBinder wrapped = new ShizukuBinderWrapper(binder);
        Class<?> stub = Class.forName("android.media.IAudioService$Stub");
        return stub.getMethod("asInterface", IBinder.class).invoke(null, wrapped);
    }

    private static String lastServiceError = null;

    private static List<?> asList(Object r) {
        if (r == null) return null;
        if (r instanceof List) return (List<?>) r;
        if (r.getClass().isArray()) {
            List<Object> l = new ArrayList<>();
            for (int i = 0; i < java.lang.reflect.Array.getLength(r); i++) l.add(java.lang.reflect.Array.get(r, i));
            return l;
        }
        return null;
    }

    private static Method findMethod(Class<?> c, String name, Class<?>... params) throws NoSuchMethodException {
        try { return c.getMethod(name, params); } catch (NoSuchMethodException ignored) {}
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Method m = k.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return m;
            } catch (NoSuchMethodException ignored) {}
        }
        throw new NoSuchMethodException(c.getName() + "." + name);
    }

    /** Names of methods on a class that mention "strateg", for diagnostics. */
    private static String strategyMethods(String className) {
        try {
            Class<?> c = Class.forName(className);
            StringBuilder sb = new StringBuilder(className.substring(className.lastIndexOf('.') + 1)).append(": ");
            java.util.TreeSet<String> names = new java.util.TreeSet<>();
            for (Method m : c.getDeclaredMethods()) {
                if (m.getName().toLowerCase().contains("strateg")) {
                    names.add(m.getName() + "(" + m.getParameterTypes().length + ")");
                }
            }
            return sb.append(names).toString();
        } catch (Throwable t) {
            return className + ": n/a";
        }
    }

    private static android.content.Context appContext() throws Exception {
        Class<?> at = Class.forName("android.app.ActivityThread");
        return (android.content.Context) at.getMethod("currentApplication").invoke(null);
    }

    /** Lists the system's audio product strategies, trying several known locations. */
    private static List<?> listStrategies(Object svc) throws Exception {
        StringBuilder svcErr = new StringBuilder();
        // 0a) AudioProductStrategy.getAudioProductStrategiesFromService(IAudioService)
        try {
            Class<?> aps = Class.forName("android.media.audiopolicy.AudioProductStrategy");
            for (Method m : aps.getDeclaredMethods()) {
                if (m.getName().equals("getAudioProductStrategiesFromService") && m.getParameterTypes().length == 1) {
                    try {
                        m.setAccessible(true);
                        Object r = m.invoke(null, svc);
                        List<?> l = asList(r);
                        if (l != null && !l.isEmpty()) return l;
                        svcErr.append("FromService returned empty; ");
                    } catch (Throwable t) {
                        svcErr.append("FromService(").append(m.getParameterTypes()[0].getSimpleName()).append("): ")
                              .append((t.getCause() != null ? t.getCause() : t)).append("; ");
                    }
                }
            }
        } catch (Throwable t) {
            svcErr.append(t).append("; ");
        }
        // 0b) IAudioService.getAudioProductStrategies(<args>) called directly through Shizuku
        try {
            Class<?> iface = Class.forName("android.media.IAudioService");
            for (Method m : iface.getMethods()) {
                if (!m.getName().equals("getAudioProductStrategies")) continue;
                Class<?>[] types = m.getParameterTypes();
                Object[] args = new Object[types.length];
                StringBuilder sig = new StringBuilder();
                for (int i = 0; i < types.length; i++) {
                    sig.append(types[i].getSimpleName()).append(' ');
                    if (types[i] == int.class) args[i] = android.os.Process.myUserHandle().hashCode();
                    else if (types[i] == boolean.class) args[i] = false;
                    else if (types[i] == String.class) args[i] = "com.android.shell";
                    else args[i] = null;
                }
                try {
                    List<?> l = asList(m.invoke(svc, args));
                    if (l != null && !l.isEmpty()) return l;
                    svcErr.append("direct(").append(sig).append(") returned empty; ");
                } catch (Throwable t) {
                    svcErr.append("direct(").append(sig).append("): ").append((t.getCause() != null ? t.getCause() : t)).append("; ");
                }
            }
        } catch (Throwable t) {
            svcErr.append(t).append("; ");
        }
        lastServiceError = svcErr.toString();
        // 1) AudioProductStrategy.getAudioProductStrategies() (static)
        try {
            Method m = findMethod(Class.forName("android.media.audiopolicy.AudioProductStrategy"), "getAudioProductStrategies");
            List<?> l = (List<?>) m.invoke(null);
            if (l != null && !l.isEmpty()) return l;
        } catch (Throwable ignored) {}
        // 2) AudioManager.getAudioProductStrategies() (static or instance)
        try {
            Class<?> am = Class.forName("android.media.AudioManager");
            Method m = findMethod(am, "getAudioProductStrategies");
            Object target = null;
            if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                target = appContext().getSystemService(android.content.Context.AUDIO_SERVICE);
            }
            List<?> l = (List<?>) m.invoke(target);
            if (l != null && !l.isEmpty()) return l;
        } catch (Throwable ignored) {}
        // 3) AudioSystem.listAudioProductStrategies(ArrayList)
        try {
            Class<?> as = Class.forName("android.media.AudioSystem");
            Method m = findMethod(as, "listAudioProductStrategies", ArrayList.class);
            ArrayList<Object> out = new ArrayList<>();
            m.invoke(null, out);
            if (!out.isEmpty()) return out;
        } catch (Throwable ignored) {}
        throw new IllegalStateException("No way found to list audio strategies. Service error: " + lastServiceError
                + " | IAudioService: " + strategyMethods("android.media.IAudioService") + " | "
                + strategyMethods("android.media.audiopolicy.AudioProductStrategy") + " | "
                + strategyMethods("android.media.AudioManager") + " | "
                + strategyMethods("android.media.AudioSystem"));
    }

    /** Finds the product strategy id used for media playback. */
    private static int mediaStrategyId(Object svc) throws Exception {
        List<?> strategies = listStrategies(svc);
        Class<?> ps = strategies.get(0).getClass();
        AudioAttributes media = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();

        Method getId = findMethod(ps, "getId");
        Method supports = null;
        try { supports = findMethod(ps, "supportsAudioAttributes", AudioAttributes.class); } catch (NoSuchMethodException ignored) {}
        Method getName = null;
        try { getName = findMethod(ps, "getName"); } catch (NoSuchMethodException ignored) {}

        if (supports != null) {
            for (Object s : strategies) {
                try {
                    if ((Boolean) supports.invoke(s, media)) return (Integer) getId.invoke(s);
                } catch (Exception ignored) {}
            }
        }
        if (getName != null) {
            for (Object s : strategies) {
                String n = String.valueOf(getName.invoke(s));
                if (n.toUpperCase().contains("MEDIA")) return (Integer) getId.invoke(s);
            }
        }
        try {
            Method byAttr = findMethod(ps, "getAudioProductStrategyForAudioAttributes", AudioAttributes.class, boolean.class);
            Object st = byAttr.invoke(null, media, false);
            if (st != null) return (Integer) getId.invoke(st);
        } catch (Throwable ignored) {}
        StringBuilder names = new StringBuilder();
        if (getName != null) for (Object s : strategies) names.append(getName.invoke(s)).append(' ');
        throw new IllegalStateException("Could not find the media audio strategy among: " + names);
    }

    private static Object speakerDevice() throws Exception {
        Class<?> ada = Class.forName("android.media.AudioDeviceAttributes");
        return ada.getConstructor(int.class, int.class, String.class)
                .newInstance(ROLE_OUTPUT, TYPE_BUILTIN_SPEAKER, "");
    }

    private static List<Method> methodsNamed(Object svc, String name) throws Exception {
        Class<?> iface = Class.forName("android.media.IAudioService");
        List<Method> out = new ArrayList<>();
        for (Method m : iface.getMethods()) if (m.getName().equals(name)) out.add(m);
        return out;
    }

    /** Builds the argument array for an IAudioService method from its parameter types. */
    private static Object[] buildArgs(Method m, int strategy, Object device) {
        Class<?>[] types = m.getParameterTypes();
        Object[] args = new Object[types.length];
        boolean intUsed = false;
        for (int i = 0; i < types.length; i++) {
            Class<?> t = types[i];
            if (t == int.class && !intUsed) { args[i] = strategy; intUsed = true; }
            else if (t == int.class) args[i] = 0;
            else if (List.class.isAssignableFrom(t)) {
                List<Object> l = new ArrayList<>();
                if (device != null) l.add(device);
                args[i] = l;
            } else if (device != null && t.isInstance(device)) args[i] = device;
            else if (t == String.class) args[i] = "com.android.shell";
            else if (t == boolean.class) args[i] = false;
            else args[i] = null;
        }
        return args;
    }

    private static Object invoke(Object svc, Method m, Object[] args) throws Exception {
        try {
            return m.invoke(svc, args);
        } catch (InvocationTargetException e) {
            Throwable c = e.getCause() != null ? e.getCause() : e;
            throw new Exception(c.getClass().getSimpleName() + ": " + c.getMessage(), c);
        }
    }

    private static Object callFirst(Object svc, String[] names, int strategy, Object device) throws Exception {
        for (String n : names) {
            for (Method m : methodsNamed(svc, n)) {
                return invoke(svc, m, buildArgs(m, strategy, device));
            }
        }
        throw new NoSuchMethodException("None of " + java.util.Arrays.toString(names)
                + " exist. IAudioService has: " + strategyMethods("android.media.IAudioService"));
    }

    /** true = force media to phone speaker, false = back to automatic routing. */
    public static void setSpeakerForced(boolean forced) throws Exception {
        Object svc = audioService();
        int strategy = mediaStrategyId(svc);
        Object result;
        if (forced) {
            result = callFirst(svc,
                    new String[]{"setPreferredDevicesForStrategy", "setPreferredDeviceForStrategy"},
                    strategy, speakerDevice());
        } else {
            result = callFirst(svc,
                    new String[]{"removePreferredDevicesForStrategy", "removePreferredDeviceForStrategy"},
                    strategy, null);
        }
        if (result instanceof Integer && ((Integer) result) != 0) {
            throw new IllegalStateException("Audio system returned error code " + result);
        }
    }

    /** Whether the media strategy is currently pinned to the built-in speaker. */
    public static boolean isSpeakerForced() throws Exception {
        Object svc = audioService();
        int strategy = mediaStrategyId(svc);
        Object res = callFirst(svc,
                new String[]{"getPreferredDevicesForStrategy", "getPreferredDeviceForStrategy"},
                strategy, null);
        if (res == null) return false;
        List<?> list;
        if (res instanceof List) list = (List<?>) res;
        else { list = new ArrayList<Object>(); ((List<Object>) list).add(res); }
        for (Object d : list) {
            int type = (Integer) d.getClass().getMethod("getType").invoke(d);
            if (type == TYPE_BUILTIN_SPEAKER) return true;
        }
        return false;
    }
}
