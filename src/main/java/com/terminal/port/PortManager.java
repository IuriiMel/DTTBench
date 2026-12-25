package com.terminal.port;

import com.fazecast.jSerialComm.SerialPort;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Registry and factory for {@link PortSession} instances.
 * Also provides utilities for discovering available system COM ports.
 * <p><b>Thread Safety:</b> This class is NOT thread-safe. All methods must be called
 * from the JavaFX Application Thread.</p>
 */
public class PortManager {
    private final Map<PortID, PortSession> sessions = new HashMap<>();
    private final SessionListener globalListener;
    private static final List<String> VIRTUAL_PORT_MARKERS = List.of(
            "com0com",
            "serial port emulator",
            "cnca",
            "cncb",
            "eterlogic",
            "vspe",
            "virtual serial port",
            "eltima",
            "fabulatech",
            "virtual serial port kit",
            "agg virtual null modem",
            "hhd",
            "free virtual serial ports",
            "seneca virtual com port",
            "advanced virtual com port"
    );
    private static final Pattern PORT_NUMBER_PATTERN = Pattern.compile("COM(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COM0COM_PATTERN = Pattern.compile("CNC([AB])(\\d+)", Pattern.CASE_INSENSITIVE);

    public PortManager(SessionListener globalListener) {
        this.globalListener = globalListener;
    }

    /**
     * @return an unmodifiable copy of the current sessions map.
     */
    public Map<PortID, PortSession> getSessions(){
        return Map.copyOf(sessions);
    }

    /**
     * Returns the session for the given port ID, creating it if it does not exist.
     */
    public PortSession getSession(PortID id) {
        return sessions.computeIfAbsent(id, portID -> new PortSession(portID, globalListener));
    }

    /**
     * Closes and removes the session for the given port ID.
     *
     * @param id the port identifier
     */
    public boolean removeSession(PortID id){
        PortSession session = sessions.remove(id);
        if (session != null) {
            return session.close();
        }
        return false;
    }

    public SessionListener getSessionListener(){
        return globalListener;
    }

    /**
     * Returns display names of available COM ports for UI components.
     */
    public List<String> getComPortDisplayNames() {
        return getComPorts().stream().map(ComPortInfo::getDisplayName).toList();
    }

    /**
     * Discovers available COM ports and identifies their types.
     * Ports belonging to a recognized com0com pair are linked together.
     *
     * @return available COM ports sorted by their numeric port number
     */
    public List<ComPortInfo> getComPorts() {
        List<ComPortInfo> portNames = new ArrayList<>();
        SerialPort[] serialPorts = SerialPort.getCommPorts();
        Map<String, String> pairedPorts = findCom0ComPairs(serialPorts);
        ComPortInfo info;

        for(SerialPort serialPort : serialPorts){
            String name = serialPort.getSystemPortName();
            String pairedPort = pairedPorts.get(name);

            if (pairedPort != null) {
                info = new ComPortInfo(name, ComPortInfo.PortType.VIRTUAL_PAIR, pairedPort);
            } else if (isVirtualPort(serialPort)) {
                info = new ComPortInfo(name, ComPortInfo.PortType.VIRTUAL, null);
            } else {
                info = new ComPortInfo(name, ComPortInfo.PortType.PHYSICAL, null);
            }

            portNames.add(info);
        }

        portNames.sort(Comparator.comparingInt(port -> {
            Matcher matcher = PORT_NUMBER_PATTERN.matcher(port.getPortName());
            return matcher.find() ? Integer.parseInt(matcher.group(1)) : Integer.MAX_VALUE;
        }));

        return portNames;
    }

    private String getPortInfo(SerialPort port) {
        return (port.getPortDescription() + " " + port.getDescriptivePortName() + " " + port.getSystemPortName()).toLowerCase(Locale.ROOT);
    }

    private boolean isVirtualPort(SerialPort port) {
        String info = getPortInfo(port);
        return VIRTUAL_PORT_MARKERS.stream().anyMatch(info::contains);
    }

    /**
     * Finds com0com port pairs using CNCA/CNCB endpoint identifiers.
     * Both ports must be detected and have matching pair identifiers.
     *
     * @param ports available system serial ports
     * @return a map containing port names and their corresponding paired ports
     */
    private Map<String, String> findCom0ComPairs(SerialPort[] ports) {
        Map<String, Map<String, String>> endpoints = new HashMap<>();
        Map<String, String> pairs = new HashMap<>();

        for (SerialPort port : ports) {
            Matcher matcher = COM0COM_PATTERN.matcher(
                    port.getDescriptivePortName()
            );

            if (matcher.find()) {
                String side = matcher.group(1).toUpperCase(Locale.ROOT);
                String pairId = matcher.group(2);

                endpoints.computeIfAbsent(pairId, k -> new HashMap<>())
                        .put(side, port.getSystemPortName());
            }
        }

        for (Map<String, String> endpoint : endpoints.values()) {
            String portA = endpoint.get("A");
            String portB = endpoint.get("B");

            if (portA != null && portB != null) {
                pairs.put(portA, portB);
                pairs.put(portB, portA);
            }
        }

        return pairs;
    }

    /**
     * Opens a serial port for the script's {@code -open} command.
     *
     * <p>If a session is already associated with the specified port, that session
     * is reused. Otherwise, the session identified by the specified {@code portID}
     * is used, or an available additional session is created.</p>
     *
     * @param portID the preferred session identifier
     * @param portName the name of the serial port to open
     * @param baudRate the communication baud rate
     * @return the session associated with the opened port, or {@code null} if
     *         the port is unavailable, cannot be opened, or no session is available
     */
    public PortSession findAndOpen(PortID portID, String portName, int baudRate) {
        String targetPort = portName.toUpperCase(Locale.ROOT);

        if (getComPorts().stream().noneMatch(port -> port.getPortName().equalsIgnoreCase(targetPort))) {
            return null;
        }

        if(sessions.isEmpty()) {
            PortSession session = getSession(portID);
            if (session.open(targetPort, baudRate)){
                return session;
            }
            removeSession(portID);
        }

        for (PortSession session : sessions.values()) {
            if (session.getPortName().equalsIgnoreCase(targetPort)) {
                if(session.open(targetPort, baudRate)){
                    return session;
                }
                removeSession(portID);
            }
        }

        PortSession targetSession = getSession(portID);
        if (!targetSession.isOpen()) {
            if (targetSession.open(targetPort, baudRate)) {
                return targetSession;
            }
            removeSession(portID);
        }

        for (PortID id : PortID.values()) {
            if (id.name().startsWith("ADDITIONAL_")) {
                PortSession session = getSession(id);
                if (!session.isOpen()) {
                    if (session.open(targetPort, baudRate)) {
                        return session;
                    }
                    removeSession(id);
                }
            }
        }
        return null;
    }

    /**
     * Closes a serial port for the script {@code -close} command.
     *
     * @return {@code true} if the port was found and closed successfully;
     *         {@code false} otherwise
     */
    public boolean findAndClose(String portName) {
        String targetPort = portName.toUpperCase(Locale.ROOT);
        for (Map.Entry<PortID, PortSession> entry : sessions.entrySet()) {
            PortSession session = entry.getValue();
            if (session.getPortName().equalsIgnoreCase(targetPort)) {
                return removeSession(session.getId());
            }
        }
        return false;
    }

    public void closeAll() {
        sessions.values().forEach(PortSession::close);
        sessions.clear();
    }
}
