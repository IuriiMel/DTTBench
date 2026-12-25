package com.terminal.port;

public class ComPortInfo {
    private final String portName;
    private final PortType type;
    private final String pairedPort;

    public ComPortInfo(String portName, PortType type, String pairedPort) {
        this.portName = portName;
        this.type = type;
        this.pairedPort = pairedPort;
    }

    public String getDisplayName() {
        return portName + type.getMarker() + (type == PortType.VIRTUAL_PAIR ? pairedPort : "");
    }

    public String getPortName() {
        return portName;
    }

    public enum PortType {
        PHYSICAL(""),
        VIRTUAL("~"),
        VIRTUAL_PAIR("↔");

        private final String marker;

        PortType(String prefix){
            this.marker = prefix;
        }

        public String getMarker(){
            return marker;
        }
    }

}
