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
package cn.crowdos.cli;

import cn.crowdos.cli.command.CommandRouter;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;

/**
 * Entry point for the CrowdOS CLI, interactive agent, and stdio MCP server.
 *
 * <p>Captures the real {@code stdout} stream and redirects {@link System#out} during execution
 * so stray console writes from legacy kernel algorithms never corrupt structured JSON/CSV/Markdown
 * output or the MCP JSON-RPC 2.0 protocol stream.</p>
 */
public final class CrowdOSCliMain {

    private static final OutputStream DISCARD_STREAM = new OutputStream() {
        @Override
        public void write(int b) {
            // intentionally discarded
        }

        @Override
        public void write(byte[] b, int off, int len) {
            // intentionally discarded
        }
    };

    private CrowdOSCliMain() {
    }

    /**
     * Testable CLI entrypoint accepting injectable I/O streams.
     *
     * @param args CLI arguments
     * @param in   input stream
     * @param out  standard output stream
     * @param err  error output stream
     * @return process exit code
     */
    public static int execute(String[] args, InputStream in, PrintStream out, PrintStream err) {
        return new CommandRouter().execute(args, in, out, err);
    }

    /**
     * Main executable Fat JAR entry point.
     *
     * @param args CLI arguments
     */
    public static void main(String[] args) {
        PrintStream realOut = System.out;
        PrintStream realErr = System.err;
        boolean mcpMode = args != null && args.length > 0 && "mcp".equalsIgnoreCase(args[0]);
        PrintStream redirectedSystemOut = mcpMode ? realErr : new PrintStream(DISCARD_STREAM);

        int exitCode;
        System.setOut(redirectedSystemOut);
        try {
            exitCode = execute(args, System.in, realOut, realErr);
        } finally {
            System.setOut(realOut);
            realOut.flush();
            realErr.flush();
        }
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }
}
