/**
 * Copyright (C) 2026 eXo Platform SAS.
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Affero General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, see<http://www.gnu.org/licenses/>.
*/
package org.exoplatform.services.document.tika;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.apache.tika.config.LoadErrorHandler;
import org.apache.tika.config.TikaConfig;
import org.apache.tika.parser.CompositeParser;
import org.apache.tika.parser.Parser;
import org.apache.tika.parser.ParserDecorator;
import org.apache.tika.utils.XMLReaderUtils;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import junit.framework.TestCase;

/**
 * Loads the test tika-config.xml with the constructor the reader service
 * calls ({@code TikaDocumentReaderServiceImpl}, {@code new TikaConfig(InputStream)}).
 * Tika skips a parser class it cannot find, with a WARN log line, and the load
 * succeeds: the first test checks that every parser class the file names is
 * loaded, the second that a class Tika does not have is the one dropped, the
 * third that the configured load error handler is the one that logs.
 */
public class TestTikaConfiguration extends TestCase
{
   private static final String TIKA_CONFIG = "/conf/portal/tika-config.xml";

   public void testEveryParserClassOfTheConfigurationIsLoaded() throws Exception
   {
      String config = configuration();
      List<String> named = namedParserClasses(config);
      assertFalse("The configuration names parser classes", named.isEmpty());
      assertEquals(named, loadedParserClasses(config));
   }

   /**
    * A parser class Tika does not have is dropped from the loaded parsers, the
    * load succeeds and every other parser of the configuration is loaded.
    */
   public void testAParserClassTikaDoesNotHaveIsDropped() throws Exception
   {
      String config = configuration();
      List<String> loadedByTheConfiguration = loadedParserClasses(config);
      String[][] replacements =
         {{"org.apache.tika.parser.microsoft.ooxml.OOXMLParser", "org.apache.tika.parser.microsoft.ooxml.OOXMLParserMissing"},
            {"org.apache.tika.parser.microsoft.rtf.RTFParser", "org.apache.tika.parser.rtf.RTFParser"},
            {"org.apache.tika.parser.odf.OpenDocumentParser", "org.apache.tika.parser.opendocument.OpenOfficeParser"}};
      for (String[] replacement : replacements)
      {
         String declared = "class=\"" + replacement[0] + "\"";
         assertTrue(replacement[0] + " is named by the configuration", config.contains(declared));
         List<String> loaded = loadedParserClasses(config.replace(declared, "class=\"" + replacement[1] + "\""));
         assertFalse(replacement[1] + " is not loaded", loaded.contains(replacement[1]));
         List<String> others = new ArrayList<>(loadedByTheConfiguration);
         others.removeIf(replacement[0]::equals);
         assertEquals("Every other parser class is loaded when " + replacement[1] + " is named", others, loaded);
      }
   }

   /**
    * The load error handler the configuration sets logs, with a WARN line, a
    * class Tika cannot find or a provider that fails to load: it does not
    * ignore them.
    */
   public void testALoadFailureIsLoggedNotIgnored() throws Exception
   {
      try (InputStream is = new ByteArrayInputStream(configuration().getBytes(StandardCharsets.UTF_8)))
      {
         assertSame(LoadErrorHandler.WARN, new TikaConfig(is).getServiceLoader().getLoadErrorHandler());
      }
   }

   private String configuration() throws Exception
   {
      try (InputStream is = TestTikaConfiguration.class.getResourceAsStream(TIKA_CONFIG))
      {
         assertNotNull(TIKA_CONFIG + " is on the classpath", is);
         return new String(is.readAllBytes(), StandardCharsets.UTF_8);
      }
   }

   private List<String> namedParserClasses(String config) throws Exception
   {
      List<String> classes = new ArrayList<>();
      try (InputStream is = new ByteArrayInputStream(config.getBytes(StandardCharsets.UTF_8)))
      {
         NodeList parsers = XMLReaderUtils.buildDOM(is).getElementsByTagName("parser");
         for (int i = 0; i < parsers.getLength(); i++)
         {
            classes.add(((Element)parsers.item(i)).getAttribute("class"));
         }
      }
      Collections.sort(classes);
      return classes;
   }

   private List<String> loadedParserClasses(String config) throws Exception
   {
      List<String> classes = new ArrayList<>();
      try (InputStream is = new ByteArrayInputStream(config.getBytes(StandardCharsets.UTF_8)))
      {
         Parser parser = new TikaConfig(is).getParser();
         for (Parser component : ((CompositeParser)parser).getAllComponentParsers())
         {
            while (component instanceof ParserDecorator)
            {
               component = ((ParserDecorator)component).getWrappedParser();
            }
            classes.add(component.getClass().getName());
         }
      }
      Collections.sort(classes);
      return classes;
   }
}
