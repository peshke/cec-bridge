package net.cecbridge;

import java.util.ArrayList;
import java.util.List;

/** One HDMI port as reported by the daemon's INPUTS command. */
final class HdmiInput {
    final int port;
    /** CEC physical address in hex, e.g. "2000"; also the key used in preferences. */
    final String route;
    final String inputId;
    /** CEC device name(s) on this port, or empty. */
    final String deviceName;

    HdmiInput(int port, String route, String inputId, String deviceName) {
        this.port = port;
        this.route = route;
        this.inputId = inputId;
        this.deviceName = deviceName;
    }

    String title() {
        return "HDMI " + port;
    }

    String label() {
        return deviceName.isEmpty() ? title() : title() + " · " + deviceName;
    }

    String serialize() {
        return port + "\t" + route + "\t" + inputId + "\t" + deviceName;
    }

    static HdmiInput parse(String line) {
        String[] p = line.split("\t", -1);
        if (p.length < 4) return null;
        try {
            return new HdmiInput(Integer.parseInt(p[0]), p[1], p[2], p[3]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static List<HdmiInput> parseAll(String text) {
        List<HdmiInput> list = new ArrayList<>();
        if (text == null) return list;
        for (String line : text.split("\n")) {
            HdmiInput in = parse(line);
            if (in != null) list.add(in);
        }
        list.sort((a, b) -> Integer.compare(a.port, b.port));
        return list;
    }

    static HdmiInput byRoute(List<HdmiInput> list, String route) {
        for (HdmiInput in : list) if (in.route.equals(route)) return in;
        return null;
    }
}
