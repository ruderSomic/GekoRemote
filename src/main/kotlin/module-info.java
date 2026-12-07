module org.geko.gekoremote {
    requires javafx.controls;
    requires javafx.fxml;
    requires kotlin.stdlib;
    requires java.sql;

    requires atlantafx.base;
    requires org.xerial.sqlitejdbc;
    requires com.sun.jna;
    requires com.sun.jna.platform;

    opens org.geko.gekoremote to javafx.fxml;
    opens org.geko.gekoremote.controller to javafx.fxml;
    opens org.geko.gekoremote.model to javafx.base;

    exports org.geko.gekoremote;
    exports org.geko.gekoremote.controller;
    exports org.geko.gekoremote.model;
    exports org.geko.gekoremote.repository;
    exports org.geko.gekoremote.service;
    exports org.geko.gekoremote.util;
}
