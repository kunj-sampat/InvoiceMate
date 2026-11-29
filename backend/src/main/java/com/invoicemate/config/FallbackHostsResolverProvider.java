package com.invoicemate.config;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.net.spi.InetAddressResolver;
import java.net.spi.InetAddressResolverProvider;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * Custom Java 21 DNS resolver that honors local overrides in hosts.txt
 * (such as Neon PostgreSQL endpoints when router DNS drops them)
 * while still delegating all other hostnames (smtp.gmail.com, Google OAuth, etc.)
 * to the standard operating system DNS resolver.
 */
public class FallbackHostsResolverProvider extends InetAddressResolverProvider {

    @Override
    public InetAddressResolver get(Configuration configuration) {
        InetAddressResolver builtin = configuration.builtinResolver();
        Map<String, List<byte[]>> overrides = loadHostsOverrides();

        return new InetAddressResolver() {
            @Override
            public Stream<InetAddress> lookupByName(String host, LookupPolicy lookupPolicy) throws UnknownHostException {
                if (host != null) {
                    List<byte[]> overrideIps = overrides.get(host.trim().toLowerCase(Locale.ROOT));
                    if (overrideIps != null && !overrideIps.isEmpty()) {
                        List<InetAddress> resolved = new ArrayList<>(overrideIps.size());
                        for (byte[] bytes : overrideIps) {
                            resolved.add(InetAddress.getByAddress(host, bytes));
                        }
                        return resolved.stream();
                    }
                }
                return builtin.lookupByName(host, lookupPolicy);
            }

            @Override
            public String lookupByAddress(byte[] addr) throws UnknownHostException {
                return builtin.lookupByAddress(addr);
            }
        };
    }

    @Override
    public String name() {
        return "InvoiceMate Fallback Hosts Resolver";
    }

    static Map<String, List<byte[]>> loadHostsOverrides() {
        Map<String, List<byte[]>> map = new ConcurrentHashMap<>();
        String[] paths = {"hosts.txt", "backend/hosts.txt", "../hosts.txt"};
        for (String p : paths) {
            File file = new File(p);
            if (!file.exists() || !file.isFile()) continue;
            try (BufferedReader br = new BufferedReader(new FileReader(file, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    int hashIdx = line.indexOf('#');
                    if (hashIdx >= 0) line = line.substring(0, hashIdx);
                    line = line.trim();
                    if (line.isEmpty()) continue;

                    String[] parts = line.split("\\s+");
                    if (parts.length < 2) continue;

                    byte[] ipBytes = parseIpv4OrLiteral(parts[0]);
                    if (ipBytes == null) continue;

                    for (int i = 1; i < parts.length; i++) {
                        String hostname = parts[i].trim().toLowerCase(Locale.ROOT);
                        if (!hostname.isEmpty()) {
                            map.computeIfAbsent(hostname, k -> new ArrayList<>()).add(ipBytes);
                        }
                    }
                }
                break;
            } catch (Exception ignored) {
            }
        }
        return map;
    }

    private static byte[] parseIpv4OrLiteral(String ipLiteral) {
        try {
            String[] octets = ipLiteral.split("\\.");
            if (octets.length == 4) {
                byte[] addr = new byte[4];
                for (int i = 0; i < 4; i++) {
                    int v = Integer.parseInt(octets[i]);
                    if (v < 0 || v > 255) return null;
                    addr[i] = (byte) v;
                }
                return addr;
            }
            return InetAddress.getByName(ipLiteral).getAddress();
        } catch (Exception e) {
            return null;
        }
    }
}
