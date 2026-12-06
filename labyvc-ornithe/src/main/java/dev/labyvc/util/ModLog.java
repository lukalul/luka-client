package dev.labyvc.util;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class ModLog {
    private static final Logger LOGGER = LogManager.getLogger("LabyVC");

    private ModLog() {}

    public static void log(LogLevel level, boolean prefix, String message, Object... args) {
        String formatted = format(message, args);
        switch (level) {
            case ERROR:
                LOGGER.error("[LabyVC] " + formatted);
                break;
            case WARN:
                LOGGER.warn("[LabyVC] " + formatted);
                break;
            case DEBUG:
                LOGGER.debug("[LabyVC] " + formatted);
                break;
            default:
                LOGGER.info("[LabyVC] " + formatted);
                break;
        }
    }

    private static String format(String template, Object... args) {
        if (template == null) return "null";
        if (args == null || args.length == 0) return template;
        StringBuilder sb = new StringBuilder();
        int argIdx = 0;
        int pos = 0;
        while (pos < template.length()) {
            int brace = template.indexOf("{}", pos);
            if (brace < 0 || argIdx >= args.length) {
                sb.append(template.substring(pos));
                break;
            }
            sb.append(template, pos, brace);
            sb.append(args[argIdx++]);
            pos = brace + 2;
        }
        return sb.toString();
    }
}
