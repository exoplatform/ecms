/*
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package org.exoplatform.ecm.webui.viewer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * The UI extensions are configured in the {@code ecm-wcm-extension} web
 * application, their classes are in this module: each configured class has to
 * exist.
 */
public class UIExtensionConfigurationTest {

  private static final Path   CONFIGURATION = Path.of("../../ecm-wcm-extension/src/main/webapp/WEB-INF/conf");

  private static final String UI_EXTENSION  = "org.exoplatform.webui.ext.UIExtension";

  @Test
  public void everyConfiguredExtensionNamesAnExistingClass() throws Exception {
    List<String> components = configuredComponents();
    assertFalse("No UI extension found under " + CONFIGURATION.toAbsolutePath(), components.isEmpty());

    List<String> missing = components.stream().filter(component -> !exists(component)).distinct().toList();

    assertEquals("Configured UI extension classes that don't exist", List.of(), missing);
  }

  private List<String> configuredComponents() throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    DocumentBuilder builder = factory.newDocumentBuilder();

    List<String> components = new ArrayList<>();
    for (Path file : configurationFiles()) {
      NodeList objects = builder.parse(file.toFile()).getElementsByTagName("object");
      for (int i = 0; i < objects.getLength(); i++) {
        Element object = (Element) objects.item(i);
        if (UI_EXTENSION.equals(object.getAttribute("type"))) {
          components.add(componentOf(object));
        }
      }
    }
    return components;
  }

  private List<Path> configurationFiles() throws IOException {
    try (Stream<Path> files = Files.walk(CONFIGURATION)) {
      return files.filter(file -> file.toString().endsWith(".xml")).filter(this::declaresUiExtension).toList();
    }
  }

  private boolean declaresUiExtension(Path file) {
    try {
      return Files.readString(file).contains(UI_EXTENSION);
    } catch (IOException e) {
      throw new IllegalStateException("Can't read " + file, e);
    }
  }

  private String componentOf(Element extension) {
    NodeList fields = extension.getElementsByTagName("field");
    for (int i = 0; i < fields.getLength(); i++) {
      Element field = (Element) fields.item(i);
      if ("component".equals(field.getAttribute("name"))) {
        return field.getTextContent().trim();
      }
    }
    return "";
  }

  private boolean exists(String className) {
    try {
      Class.forName(className, false, getClass().getClassLoader());
      return true;
    } catch (ClassNotFoundException e) {
      return false;
    }
  }
}
