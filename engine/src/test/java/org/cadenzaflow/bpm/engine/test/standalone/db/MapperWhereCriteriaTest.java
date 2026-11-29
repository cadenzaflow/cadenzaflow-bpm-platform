/*
 * Copyright Camunda Services GmbH and/or licensed to Camunda Services GmbH
 * under one or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information regarding copyright
 * ownership. Camunda licenses this file to you under the Apache License,
 * Version 2.0; you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.cadenzaflow.bpm.engine.test.standalone.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

/**
 * Reads the MyBatis mappers of the engine and checks how the criteria of
 * every <code>&lt;where&gt;</code> element are joined.
 *
 * <p>MyBatis removes an <code>and</code> or <code>or</code> at the start of
 * what a <code>&lt;where&gt;</code> element renders, but it adds none. A
 * criterion that can come after another one and does not start with
 * <code>and</code> or <code>or</code> therefore gives a statement like
 * <code>where A_ = ? B_ = ?</code>, which the database rejects. Every
 * criterion works alone, so a test with one criterion does not show it.</p>
 *
 * <p>The rule: within a <code>&lt;where&gt;</code> element (or a
 * <code>&lt;trim&gt;</code> element with <code>prefixOverrides</code>), every
 * part that can come after another part starts with <code>and</code>,
 * <code>or</code> or the placeholder <code>${queryType}</code>, which renders
 * one of the two. The parts are the text and the elements directly inside the
 * element; the content of an <code>&lt;include&gt;</code> counts as written
 * in its place.</p>
 */
public class MapperWhereCriteriaTest {

  protected static final String MAPPINGS = "org/cadenzaflow/bpm/engine/impl/mapping/mappings.xml";

  protected static final Set<String> JOINS = new HashSet<>(Arrays.asList("and", "or", "${querytype}"));

  protected static final Set<String> SCOPES = new HashSet<>(Arrays.asList("where", "trim", "set"));

  protected static final Pattern FIRST_WORD = Pattern.compile("[$#]\\{[^}]*\\}|\\w+|\\S");

  protected static final Pattern SQL_COMMENT = Pattern.compile("--[^\\n]*|/\\*.*?\\*/", Pattern.DOTALL);

  @Test
  public void shouldJoinTheCriteriaOfEveryWhereElement() throws Exception {
    // given
    Mappers mappers = new Mappers();
    Document mappings = parse(resource(MAPPINGS));
    NodeList entries = mappings.getElementsByTagName("mapper");
    for (int i = 0; i < entries.getLength(); i++) {
      String name = ((Element) entries.item(i)).getAttribute("resource");
      mappers.add(name.substring(name.lastIndexOf('/') + 1), parse(resource(name)));
    }
    assertThat(mappers.documents).isNotEmpty();

    // when
    List<String> violations = mappers.check();

    // then
    assertThat(violations).isEmpty();
    assertThat(mappers.scopes).isGreaterThan(0);
  }

  @Test
  public void shouldReportACriterionWithoutJoin() throws Exception {
    // given
    Mappers mappers = mapper(
        "<select id='selectA'>select * from A"
      + "  <where>"
      + "    <if test='x != null'>X_ = #{x}</if>"
      + "    <if test='y != null'>Y_ = #{y}</if>"
      + "    <if test='z != null'>and Z_ = #{z}</if>"
      + "  </where>"
      + "</select>");

    // when
    List<String> violations = mappers.check();

    // then
    assertThat(violations).hasSize(1);
    assertThat(violations.get(0)).contains("test.xml, select selectA", "Y_ = #{y}");
  }

  @Test
  public void shouldReportACriterionWithoutJoinInAnIncludedFragment() throws Exception {
    // given
    Mappers mappers = mapper(
        "<sql id='ids'>"
      + "  ID_ in <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
      + "</sql>"
      + "<sql id='criteria'>"
      + "  <if test='x != null'>X_ = #{x}</if>"
      + "  <if test='ids != null'><bind name='n' value='1'/><include refid='ids'/></if>"
      + "</sql>"
      + "<update id='updateA'>update A set B_ = 1"
      + "  <where><include refid='criteria'/></where>"
      + "</update>");

    // when
    List<String> violations = mappers.check();

    // then
    assertThat(violations).hasSize(1);
    assertThat(violations.get(0)).contains("test.xml, update updateA", "ID_ in", "test.xml, sql ids");
  }

  @Test
  public void shouldAcceptJoinedCriteria() throws Exception {
    // given
    Mappers mappers = mapper(
        "<sql id='ids'>"
      + "  and ID_ in <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
      + "</sql>"
      + "<select id='selectA'>select * from A"
      + "  <where>"
      + "    <if test='x != null'>and X_ = #{x}</if>"
      + "    <if test='ids != null'><include refid='ids'/></if>"
      + "    <choose>"
      + "      <when test='y != null'>${queryType} Y_ = #{y}</when>"
      + "      <otherwise>or Y_ is null</otherwise>"
      + "    </choose>"
      + "    and Z_ in (select Z_ from B <where><if test='z != null'>Z_ = #{z}</if></where>)"
      + "  </where>"
      + "</select>");

    // when
    List<String> violations = mappers.check();

    // then
    assertThat(violations).isEmpty();
    assertThat(mappers.scopes).isEqualTo(2);
  }

  // helper ////////////////////////////////////////////////////////////////////

  protected Mappers mapper(String statements) throws Exception {
    String xml = "<mapper namespace='test'>" + statements + "</mapper>";
    Mappers mappers = new Mappers();
    mappers.add("test.xml", parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))));
    return mappers;
  }

  protected InputStream resource(String name) {
    InputStream stream = getClass().getClassLoader().getResourceAsStream(name);
    assertThat(stream).as(name).isNotNull();
    return stream;
  }

  protected Document parse(InputStream stream) throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setIgnoringComments(true);
    factory.setCoalescing(true);
    DocumentBuilder builder = factory.newDocumentBuilder();
    // the document type of a mapper points to mybatis.org; it is not fetched
    builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
    try (InputStream in = stream) {
      return builder.parse(in);
    }
  }

  protected static String firstWord(String sql) {
    Matcher matcher = FIRST_WORD.matcher(SQL_COMMENT.matcher(sql).replaceAll(" "));
    return matcher.find() ? matcher.group().toLowerCase() : null;
  }

  protected static List<Node> children(Node node) {
    List<Node> children = new ArrayList<>();
    for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (child.getNodeType() == Node.ELEMENT_NODE || child.getNodeType() == Node.TEXT_NODE) {
        children.add(child);
      }
    }
    return children;
  }

  /** The mappers that are checked together; a fragment can be in another mapper. */
  protected static class Mappers {

    protected Map<Document, String> documents = new HashMap<>();
    protected Map<String, Element> fragments = new HashMap<>();
    protected List<String> violations = new ArrayList<>();
    protected int scopes = 0;

    protected void add(String fileName, Document document) {
      documents.put(document, fileName);
      String namespace = document.getDocumentElement().getAttribute("namespace");
      NodeList sqls = document.getElementsByTagName("sql");
      for (int i = 0; i < sqls.getLength(); i++) {
        Element sql = (Element) sqls.item(i);
        fragments.put(namespace + "." + sql.getAttribute("id"), sql);
      }
    }

    protected List<String> check() {
      for (Document document : documents.keySet()) {
        for (String tag : Arrays.asList("where", "trim")) {
          NodeList elements = document.getElementsByTagName(tag);
          for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if ("where".equals(tag) || element.hasAttribute("prefixOverrides")) {
              scopes++;
              checkScope(element);
            }
          }
        }
      }
      return violations;
    }

    protected void checkScope(Element scope) {
      boolean preceded = false;
      for (Node part : parts(scope, 0)) {
        if (part.getNodeType() == Node.ELEMENT_NODE && SCOPES.contains(part.getNodeName())) {
          // renders its own keyword and is checked on its own
          preceded = true;
          continue;
        }
        List<Node> starts = new ArrayList<>();
        collectStarts(part, starts, 0);
        for (Node start : starts) {
          String word = firstWord(start.getNodeValue());
          boolean closesBracket = part == start && ")".equals(word);
          if (preceded && !JOINS.contains(word) && !closesBracket) {
            violations.add(describe(scope, start));
          }
        }
        preceded = preceded || !starts.isEmpty();
      }
    }

    /** The text and the elements directly inside the scope, with every include replaced by its content. */
    protected List<Node> parts(Node parent, int depth) {
      List<Node> parts = new ArrayList<>();
      for (Node child : children(parent)) {
        if (child.getNodeType() == Node.ELEMENT_NODE && "include".equals(child.getNodeName())) {
          parts.addAll(parts(fragment((Element) child, depth), depth + 1));
        } else {
          parts.add(child);
        }
      }
      return parts;
    }

    /**
     * Collects the texts that what the node renders can start with.
     *
     * @return true if the node always renders text
     */
    protected boolean collectStarts(Node node, List<Node> starts, int depth) {
      if (node.getNodeType() == Node.TEXT_NODE) {
        if (firstWord(node.getNodeValue()) == null) {
          return false;
        }
        starts.add(node);
        return true;
      }
      Element element = (Element) node;
      switch (element.getNodeName()) {
        case "bind":
          return false;
        case "where":
        case "trim":
        case "set":
          // renders its own keyword and is checked on its own
          return false;
        case "include":
          return collectStartsOfContent(fragment(element, depth), starts, depth + 1);
        case "foreach":
          String open = element.getAttribute("open");
          if (firstWord(open) != null) {
            starts.add(element.getAttributeNode("open"));
          } else {
            collectStartsOfContent(element, starts, depth);
          }
          // the collection can be empty
          return false;
        case "choose":
          boolean everyBranchRenders = true;
          boolean hasOtherwise = false;
          for (Node branch : children(element)) {
            if (branch.getNodeType() == Node.ELEMENT_NODE) {
              everyBranchRenders &= collectStartsOfContent(branch, starts, depth);
              hasOtherwise |= "otherwise".equals(branch.getNodeName());
            }
          }
          return everyBranchRenders && hasOtherwise;
        default:
          // if, when, otherwise: the content is rendered or it is not
          collectStartsOfContent(element, starts, depth);
          return false;
      }
    }

    protected boolean collectStartsOfContent(Node parent, List<Node> starts, int depth) {
      for (Node child : children(parent)) {
        if (collectStarts(child, starts, depth)) {
          return true;
        }
      }
      return false;
    }

    protected Element fragment(Element include, int depth) {
      String refid = include.getAttribute("refid");
      String namespace = include.getOwnerDocument().getDocumentElement().getAttribute("namespace");
      Element fragment = fragments.containsKey(refid) ? fragments.get(refid) : fragments.get(namespace + "." + refid);
      assertThat(fragment).as("the fragment '%s' that %s includes", refid, statement(include)).isNotNull();
      assertThat(depth).as("includes nested in '%s'", refid).isLessThan(20);
      return fragment;
    }

    protected String describe(Element scope, Node start) {
      Node owner = start.getNodeType() == Node.ATTRIBUTE_NODE ? ((Attr) start).getOwnerElement() : start;
      String sql = start.getNodeValue().trim().replaceAll("\\s+", " ");
      return String.format("%s: '%s' (written in %s) can come after another criterion of the %s element,"
          + " but does not start with 'and' or 'or'",
          statement(scope), sql.length() > 80 ? sql.substring(0, 80) + "..." : sql, statement(owner),
          scope.getNodeName());
    }

    /** File, kind and id of the statement or fragment the node is written in. */
    protected String statement(Node node) {
      Node statement = node;
      while (statement.getParentNode() != null
          && statement.getParentNode() != statement.getOwnerDocument().getDocumentElement()) {
        statement = statement.getParentNode();
      }
      return String.format("%s, %s %s", documents.get(node.getOwnerDocument()), statement.getNodeName(),
          ((Element) statement).getAttribute("id"));
    }
  }

}
