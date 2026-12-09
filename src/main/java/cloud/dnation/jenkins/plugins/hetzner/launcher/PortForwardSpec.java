/*
 *     Copyright 2026 https://dnation.cloud
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *          http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package cloud.dnation.jenkins.plugins.hetzner.launcher;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One remote port forward requested over the agent's SSH connection.
 * <p>
 * The agent VM listens on {@code bindAddress:bindPort}; every connection to it is tunnelled back to the
 * Jenkins controller, which opens a connection to {@code targetHost:targetPort}. This lets agents that are
 * outside the internal network reach selected internal services without any VPN.
 * <p>
 * Text format, one entry per line ({@code #} starts a comment):
 * <pre>
 *   [bindAddress:]bindPort=targetHost:targetPort
 *   127.0.0.17:8888=srv17.example.com:8888
 * </pre>
 * If {@code bindAddress} is omitted, {@code 127.0.0.1} is used.
 */
public final class PortForwardSpec {
    public static final String DEFAULT_BIND_ADDRESS = "127.0.0.1";

    private static final Pattern LINE = Pattern.compile(
            "^(?:(?<bindAddr>[0-9A-Za-z.\\-]+):)?(?<bindPort>\\d{1,5})\\s*=\\s*(?<host>[0-9A-Za-z.\\-]+):(?<port>\\d{1,5})$");

    private final String bindAddress;
    private final int bindPort;
    private final String targetHost;
    private final int targetPort;

    public PortForwardSpec(String bindAddress, int bindPort, String targetHost, int targetPort) {
        this.bindAddress = Objects.requireNonNull(bindAddress, "bindAddress");
        this.bindPort = checkPort(bindPort);
        this.targetHost = Objects.requireNonNull(targetHost, "targetHost");
        this.targetPort = checkPort(targetPort);
    }

    private static int checkPort(int port) {
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Port out of range: " + port);
        }
        return port;
    }

    public String getBindAddress() {
        return bindAddress;
    }

    public int getBindPort() {
        return bindPort;
    }

    public String getTargetHost() {
        return targetHost;
    }

    public int getTargetPort() {
        return targetPort;
    }

    /**
     * Line to add to {@code /etc/hosts} on the agent so that the original host name resolves to the
     * tunnel endpoint, or {@code null} when the target is an IP address (nothing to map).
     */
    public String getHostsEntry() {
        if (targetHost.matches("[0-9.]+") || targetHost.contains(":")) {
            return null;
        }
        return bindAddress + " " + targetHost;
    }

    /**
     * Builds the shell snippet that adds the {@link #getHostsEntry() hosts entries} of the given specs to
     * {@code /etc/hosts} (idempotent) and then reloads dnsmasq if it is running, because dnsmasq reads
     * {@code /etc/hosts} only on start or reload. If dnsmasq is not running, the reload part does nothing and
     * exits with status 0. The snippet contains no single quotes, so it can be wrapped in {@code sh -c '...'}.
     *
     * @return the snippet, or {@code null} if no spec has a host name target
     */
    public static String buildHostsUpdateScript(List<PortForwardSpec> specs) {
        final StringBuilder script = new StringBuilder();
        for (PortForwardSpec spec : specs) {
            final String entry = spec.getHostsEntry();
            if (entry == null) {
                continue;
            }
            if (script.length() > 0) {
                script.append(" && ");
            }
            script.append("{ grep -qxF \"").append(entry).append("\" /etc/hosts || echo \"")
                    .append(entry).append("\" >> /etc/hosts; }");
        }
        if (script.length() == 0) {
            return null;
        }
        script.append(" && { if command -v systemctl >/dev/null 2>&1")
                .append(" && systemctl is-active --quiet dnsmasq 2>/dev/null;")
                .append(" then systemctl reload dnsmasq; fi; }");
        return script.toString();
    }

    /**
     * Parses the multi-line text from the server template configuration.
     *
     * @throws IllegalArgumentException with the offending line number if a line is invalid
     */
    public static List<PortForwardSpec> parse(String text) {
        if (text == null || text.isBlank()) {
            return Collections.emptyList();
        }
        final List<PortForwardSpec> result = new ArrayList<>();
        final String[] lines = text.split("\\r?\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            final int comment = line.indexOf('#');
            if (comment >= 0) {
                line = line.substring(0, comment);
            }
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }
            final Matcher m = LINE.matcher(line);
            if (!m.matches()) {
                throw new IllegalArgumentException("Line " + (i + 1) + ": expected "
                        + "'[bindAddress:]bindPort=targetHost:targetPort', got '" + line + "'");
            }
            final String bindAddr = m.group("bindAddr") != null ? m.group("bindAddr") : DEFAULT_BIND_ADDRESS;
            try {
                result.add(new PortForwardSpec(bindAddr, Integer.parseInt(m.group("bindPort")),
                        m.group("host"), Integer.parseInt(m.group("port"))));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Line " + (i + 1) + ": " + e.getMessage(), e);
            }
        }
        return result;
    }

    @Override
    public String toString() {
        return bindAddress + ":" + bindPort + " -> " + targetHost + ":" + targetPort;
    }
}
