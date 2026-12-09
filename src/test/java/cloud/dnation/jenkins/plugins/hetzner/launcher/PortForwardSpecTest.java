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

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PortForwardSpecTest {

    @Test
    void parsesEntriesCommentsAndDefaults() {
        final List<PortForwardSpec> specs = PortForwardSpec.parse(
                "# internal services\n"
                        + "127.0.0.17:8888=srv17.example.com:8888\r\n"
                        + "\n"
                        + "  8183 = srv38.example.com:8183   # default bind address\n");
        assertEquals(2, specs.size());

        assertEquals("127.0.0.17", specs.get(0).getBindAddress());
        assertEquals(8888, specs.get(0).getBindPort());
        assertEquals("srv17.example.com", specs.get(0).getTargetHost());
        assertEquals(8888, specs.get(0).getTargetPort());
        assertEquals("127.0.0.17 srv17.example.com", specs.get(0).getHostsEntry());

        assertEquals(PortForwardSpec.DEFAULT_BIND_ADDRESS, specs.get(1).getBindAddress());
        assertEquals(8183, specs.get(1).getBindPort());
    }

    @Test
    void emptyInputYieldsNoEntries() {
        assertTrue(PortForwardSpec.parse(null).isEmpty());
        assertTrue(PortForwardSpec.parse("  \n # only a comment\n").isEmpty());
    }

    @Test
    void ipTargetHasNoHostsEntry() {
        assertNull(PortForwardSpec.parse("127.0.0.5:22=192.168.1.5:22").get(0).getHostsEntry());
    }

    @Test
    void rejectsInvalidLinesWithLineNumber() {
        final IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PortForwardSpec.parse("8888=srv17.example.com:8888\nnot-valid"));
        assertTrue(e.getMessage().startsWith("Line 2:"), e.getMessage());

        assertThrows(IllegalArgumentException.class, () -> PortForwardSpec.parse("70000=host:80"));
        assertThrows(IllegalArgumentException.class, () -> PortForwardSpec.parse("80=host:0"));
    }

    @Test
    void hostsUpdateScriptAddsEntriesAndReloadsDnsmasq() {
        final String script = PortForwardSpec.buildHostsUpdateScript(PortForwardSpec.parse(
                "127.0.0.17:8888=srv17.example.com:8888\n"
                        + "127.0.0.5:22=192.168.1.5:22\n"));
        assertTrue(script.contains("grep -qxF \"127.0.0.17 srv17.example.com\" /etc/hosts"), script);
        assertTrue(script.contains("echo \"127.0.0.17 srv17.example.com\" >> /etc/hosts"), script);
        assertFalse(script.contains("192.168.1.5"), script);

        final int reload = script.indexOf("systemctl reload dnsmasq");
        assertTrue(reload > 0, script);
        assertTrue(reload > script.lastIndexOf("/etc/hosts"), script);
        assertTrue(script.contains("systemctl is-active --quiet dnsmasq"), script);

        assertFalse(script.contains("'"), script);
    }

    @Test
    void hostsUpdateScriptIsNullForIpTargetsOnly() {
        assertNull(PortForwardSpec.buildHostsUpdateScript(PortForwardSpec.parse("127.0.0.5:22=192.168.1.5:22")));
    }
}
