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
package org.cadenzaflow.bpm.util;

import org.junit.rules.TestRule;
import org.junit.runner.Description;
import org.junit.runners.model.Statement;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chromium.HasCdp;
import org.openqa.selenium.logging.LogEntry;
import org.openqa.selenium.logging.LogType;
import org.openqa.selenium.remote.Augmenter;
import org.openqa.selenium.remote.RemoteWebDriver;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.logging.Logger;

/**
 * Shows what the browser saw when a selenium test fails: a screenshot, the
 * requests the page sent with the answers of the server, the cookies and the
 * console of the browser.
 */
public class SeleniumScreenshotRule implements TestRule {

  private static final String OUTPUT_DIR_PROPERTY_NAME = "selenium.screenshot.directory";

  /**
   * Runs in every page before its own scripts and notes each request of the
   * page with the answer of the server. The notes are kept in the session
   * store of the tab, so they are still there after the test opened the next
   * page. A password is never noted, only its length.
   */
  private static final String REQUEST_RECORDER = String.join("\n",
      "(function () {",
      "  if (window.qaRequestRecorder) { return; }",
      "  window.qaRequestRecorder = true;",
      "  function keep(line) {",
      "    try {",
      "      var now = new Date();",
      "      var time = now.toTimeString().substring(0, 8) + '.' + ('00' + now.getMilliseconds()).slice(-3);",
      "      var lines = JSON.parse(window.sessionStorage.getItem('qaRequestLog') || '[]');",
      "      lines.push(time + ' ' + line);",
      "      window.sessionStorage.setItem('qaRequestLog', JSON.stringify(lines.slice(-100)));",
      "    } catch (e) { /* a page without a session store */ }",
      "  }",
      "  function end(value) { return value ? '...' + String(value).slice(-6) : 'none'; }",
      "  function tokenCookie() { return (document.cookie.match(/XSRF-TOKEN=([^;]*)/) || [])[1]; }",
      "  var proto = XMLHttpRequest.prototype;",
      "  var open = proto.open, send = proto.send, setRequestHeader = proto.setRequestHeader;",
      "  proto.open = function (method, url) {",
      "    this.qaRequest = { method: method, url: url };",
      "    return open.apply(this, arguments);",
      "  };",
      "  proto.setRequestHeader = function (name, value) {",
      "    if (this.qaRequest && /^x-xsrf-token$/i.test(name)) { this.qaRequest.token = value; }",
      "    return setRequestHeader.apply(this, arguments);",
      "  };",
      "  proto.send = function (body) {",
      "    var xhr = this, request = xhr.qaRequest || {};",
      "    var sent = '';",
      "    if (typeof body === 'string' && /\\/auth\\/user\\//.test(request.url)) {",
      "      sent = ', sent: ' + body.replace(/(password\"?[=:]\"?)([^&\"]*)/,",
      "          function (all, name, value) { return name + '<' + value.length + ' characters>'; });",
      "    }",
      "    var cookieBefore = tokenCookie();",
      "    xhr.addEventListener('loadend', function () {",
      "      var answer = '';",
      "      try {",
      "        if (xhr.status >= 400) { answer = ', answer: ' + String(xhr.responseText).substring(0, 300); }",
      "      } catch (e) { /* not a text answer */ }",
      "      keep(request.method + ' ' + request.url + ' -> ' + xhr.status",
      "          + ', token header ' + end(request.token)",
      "          + ', token cookie ' + end(cookieBefore) + ' before and ' + end(tokenCookie()) + ' after'",
      "          + sent + answer);",
      "    });",
      "    return send.apply(this, arguments);",
      "  };",
      "})();");

  /** The browsers that already run {@link #REQUEST_RECORDER}. */
  private static final Set<WebDriver> RECORDED = Collections.newSetFromMap(new WeakHashMap<WebDriver, Boolean>());

  private static Logger log = Logger.getAnonymousLogger();

  protected WebDriver webDriver;

  public SeleniumScreenshotRule(WebDriver driver) {
    if (driver instanceof RemoteWebDriver) {
      webDriver = new Augmenter().augment(driver);
    } else {
      webDriver = driver;
    }
  }

  @Override
  public Statement apply(final Statement base, final Description description) {
    return new Statement() {

      @Override
      public void evaluate() throws Throwable {
        recordRequests();
        try {
          base.evaluate();
        } catch (Throwable t) {
          log.info("Test failed. Attempting to create a screenshot.");
          try {
            captureScreenShot(description);
          } catch (Throwable screenshotFailure) {
            // the report has to show why the test failed, not why the screenshot did
            log.severe("No screenshot created: " + screenshotFailure);
          }
          logBrowserState();
          throw t;
        }
      }

      public void captureScreenShot(Description describe) {
        String screenshotDirectory = System.getProperty(OUTPUT_DIR_PROPERTY_NAME);

        if (screenshotDirectory == null) {
          log.info("No screenshot created, because no output directory is specified. "
              + "Set the system property " + OUTPUT_DIR_PROPERTY_NAME + " to resolve this.");
          return;
        }

        log.info("Page at the failure: " + webDriver.getCurrentUrl());

        File scrFile = ((TakesScreenshot) webDriver).getScreenshotAs(OutputType.FILE);
        String now = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        String scrFilename = describe.getClassName() + "-" + describe.getMethodName() + "-" + now + ".png";
        File outputFile = new File(screenshotDirectory, scrFilename);

        try {
          Files.createDirectories(outputFile.toPath().getParent());
          Files.copy(scrFile.toPath(), outputFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ioe) {
          log.severe("No screenshot created due to an error on copying: " + ioe.getMessage());
          return;
        }

        log.info("Screenshot created at: " + outputFile.getPath());
      }

    };
  }

  /**
   * Makes every page of the browser note its requests, see
   * {@link #REQUEST_RECORDER}. Only a browser of the Chrome family can do
   * that; with another one the failure report has no requests.
   */
  protected void recordRequests() {
    try {
      if (webDriver instanceof HasCdp && RECORDED.add(webDriver)) {
        ((HasCdp) webDriver).executeCdpCommand("Page.addScriptToEvaluateOnNewDocument",
            Collections.<String, Object>singletonMap("source", REQUEST_RECORDER));
      }
    } catch (Throwable t) {
      log.severe("The requests of the pages are not recorded: " + t);
    }
  }

  /**
   * Writes the requests, the cookies and the console of the browser to the
   * log. Each part is read on its own, so that one part that cannot be read
   * does not hide the others, and none of them changes the result of the test.
   */
  protected void logBrowserState() {
    try {
      Object requests = ((JavascriptExecutor) webDriver).executeScript(
          "return JSON.parse(window.sessionStorage.getItem('qaRequestLog') || '[]');");
      for (Object request : (List<?>) requests) {
        log.info("Request before the failure: " + request);
      }
    } catch (Throwable t) {
      log.severe("Requests not read: " + t);
    }

    try {
      // asks the browser itself, to see also the cookies of other paths than the one of the page
      Map<String, Object> answer = ((HasCdp) webDriver).executeCdpCommand("Storage.getCookies",
          Collections.<String, Object>emptyMap());
      for (Object entry : (List<?>) answer.get("cookies")) {
        Map<?, ?> cookie = (Map<?, ?>) entry;
        String value = String.valueOf(cookie.get("value"));
        log.info("Cookie at the failure: " + cookie.get("name")
            + " ..." + value.substring(Math.max(0, value.length() - 6))
            + ", domain " + cookie.get("domain") + ", path " + cookie.get("path"));
      }
    } catch (Throwable t) {
      log.severe("Cookies not read: " + t);
    }

    try {
      for (LogEntry entry : webDriver.manage().logs().get(LogType.BROWSER)) {
        log.info("Browser console: " + entry.getLevel() + " " + entry.getMessage());
      }
    } catch (Throwable t) {
      log.severe("Browser console not read: " + t);
    }
  }
}
