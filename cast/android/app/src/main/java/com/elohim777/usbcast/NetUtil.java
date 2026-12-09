package com.elohim777.usbcast;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/** USB tether and loopback only. Wi-Fi addresses are refused. */
final class NetUtil {
    private NetUtil() {}

    static boolean isUsbName(String name) {
        if (name == null) return false;
        String n = name.toLowerCase();
        return n.startsWith("rndis") || n.startsWith("usb") || n.startsWith("ncm");
    }

    static boolean isAllowedLocal(InetAddress local) {
        if (local == null) return false;
        if (local.isLoopbackAddress()) return true;
        String name = interfaceName(local);
        return name != null && isUsbName(name);
    }

    static boolean isAllowedRemote(InetAddress remote) {
        if (remote == null) return false;
        if (remote.isLoopbackAddress()) return true;
        return sharesUsbSubnet(remote);
    }

    /** IPv4 of the USB tether interface, or null if tethering is off. */
    static String usbIpv4() {
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || !isUsbName(nif.getName())) continue;
                for (InetAddress address : Collections.list(nif.getInetAddresses())) {
                    if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                        return address.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    private static String interfaceName(InetAddress address) {
        try {
            NetworkInterface nif = NetworkInterface.getByInetAddress(address);
            return nif == null ? null : nif.getName();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static boolean sharesUsbSubnet(InetAddress remote) {
        if (!(remote instanceof Inet4Address)) return false;
        int peer = ipv4(remote.getAddress());
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || !isUsbName(nif.getName())) continue;
                for (java.net.InterfaceAddress ia : nif.getInterfaceAddresses()) {
                    if (!(ia.getAddress() instanceof Inet4Address)) continue;
                    int prefix = ia.getNetworkPrefixLength();
                    if (prefix < 1 || prefix > 32) prefix = 24;
                    int mask = prefix == 32 ? -1 : (int) (0xffffffffL << (32 - prefix));
                    int local = ipv4(ia.getAddress().getAddress());
                    if ((local & mask) == (peer & mask)) return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    private static int ipv4(byte[] b) {
        return ((b[0] & 0xff) << 24) | ((b[1] & 0xff) << 16) | ((b[2] & 0xff) << 8) | (b[3] & 0xff);
    }
}
