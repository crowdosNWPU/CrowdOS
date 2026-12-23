/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * imitations under the License.
 */
package cn.crowdos.cli.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Zero-dependency CLI argument parser supporting {@code --opt value}, {@code --opt=value},
 * boolean flags ({@code --flag}), and positional arguments.
 */
public final class CliArgs {

    private final List<String> positionals;
    private final Map<String, String> options;

    private CliArgs(List<String> positionals, Map<String, String> options) {
        this.positionals = Collections.unmodifiableList(positionals);
        this.options = Collections.unmodifiableMap(options);
    }

    /**
     * Parses raw CLI arguments starting at {@code offset}.
     *
     * @param args         full argument array
     * @param offset       index where subcommand options begin
     * @param booleanFlags option names (without leading {@code --}) that do not require a value
     * @return parsed {@link CliArgs}
     */
    public static CliArgs parse(String[] args, int offset, Set<String> booleanFlags) {
        List<String> positionals = new ArrayList<>();
        Map<String, String> options = new LinkedHashMap<>();
        if (args == null) {
            return new CliArgs(positionals, options);
        }
        Set<String> flags = booleanFlags == null ? Collections.<String>emptySet() : booleanFlags;

        for (int i = Math.max(0, offset); i < args.length; i++) {
            String token = args[i];
            if (token == null) {
                continue;
            }
            if (token.startsWith("--")) {
                String body = token.substring(2);
                int eqIdx = body.indexOf('=');
                if (eqIdx >= 0) {
                    String key = body.substring(0, eqIdx).trim().toLowerCase(Locale.ROOT);
                    String val = body.substring(eqIdx + 1);
                    if (key.isEmpty()) {
                        throw new CliParseException("Empty option name in '" + token + "'");
                    }
                    options.put(key, val);
                } else {
                    String key = body.trim().toLowerCase(Locale.ROOT);
                    if (key.isEmpty()) {
                        throw new CliParseException("Empty option name '--'");
                    }
                    if (flags.contains(key)) {
                        if (i + 1 < args.length && isBooleanLiteral(args[i + 1])) {
                            options.put(key, args[++i]);
                        } else {
                            options.put(key, "true");
                        }
                    } else {
                        if (i + 1 >= args.length) {
                            throw new CliParseException("Option '--" + key + "' requires a value");
                        }
                        options.put(key, args[++i]);
                    }
                }
            } else if ("-h".equals(token)) {
                options.put("help", "true");
            } else if ("-v".equals(token)) {
                options.put("version", "true");
            } else {
                positionals.add(token);
            }
        }
        return new CliArgs(positionals, options);
    }

    private static boolean isBooleanLiteral(String value) {
        return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value);
    }

    public List<String> getPositionals() {
        return positionals;
    }

    public boolean hasOption(String name) {
        return options.containsKey(name.toLowerCase(Locale.ROOT));
    }

    public String getOption(String name) {
        return options.get(name.toLowerCase(Locale.ROOT));
    }

    public String getOption(String name, String defaultValue) {
        String val = getOption(name);
        return (val == null || val.trim().isEmpty()) ? defaultValue : val;
    }

    public String getRequiredOption(String name) {
        String val = getOption(name);
        if (val == null || val.trim().isEmpty()) {
            throw new CliParseException("Missing required option '--" + name + "'");
        }
        return val.trim();
    }

    public boolean getFlag(String name, boolean defaultValue) {
        String val = getOption(name);
        if (val == null) {
            return defaultValue;
        }
        if ("true".equalsIgnoreCase(val.trim()) || "1".equals(val.trim()) || "yes".equalsIgnoreCase(val.trim())) {
            return true;
        }
        if ("false".equalsIgnoreCase(val.trim()) || "0".equals(val.trim()) || "no".equalsIgnoreCase(val.trim())) {
            return false;
        }
        throw new CliParseException("Invalid boolean value for '--" + name + "': " + val);
    }

    public long getLongOption(String name, long defaultValue) {
        String val = getOption(name);
        if (val == null || val.trim().isEmpty()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(val.trim());
        } catch (NumberFormatException e) {
            throw new CliParseException("Invalid integer for '--" + name + "': " + val, e);
        }
    }

    public Integer getOptionalIntOption(String name) {
        String val = getOption(name);
        if (val == null || val.trim().isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(Integer.parseInt(val.trim()));
        } catch (NumberFormatException e) {
            throw new CliParseException("Invalid integer for '--" + name + "': " + val, e);
        }
    }

    public int getIntOption(String name, int defaultValue) {
        Integer value = getOptionalIntOption(name);
        return value == null ? defaultValue : value.intValue();
    }
}
