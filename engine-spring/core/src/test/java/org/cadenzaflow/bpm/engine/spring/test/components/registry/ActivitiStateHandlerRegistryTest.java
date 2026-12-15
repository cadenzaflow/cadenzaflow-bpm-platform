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
package org.cadenzaflow.bpm.engine.spring.test.components.registry;

import static org.junit.Assert.assertEquals;

import java.util.Collections;
import java.util.Locale;

import org.cadenzaflow.bpm.engine.spring.components.registry.ActivitiStateHandlerRegistration;
import org.cadenzaflow.bpm.engine.spring.components.registry.ActivitiStateHandlerRegistry;
import org.junit.Test;

public class ActivitiStateHandlerRegistryTest {

  @Test
  public void shouldFindRegistrationIgnoringCaseIndependentOfDefaultLocale() {
    Locale previous = Locale.getDefault();
    Locale.setDefault(Locale.forLanguageTag("tr-TR"));
    try {
      ActivitiStateHandlerRegistry registry = new ActivitiStateHandlerRegistry();
      registry.registerActivitiStateHandler(new ActivitiStateHandlerRegistration(
          Collections.<Integer, String>emptyMap(), null, null, "Init", "handler", -1, -1, "Order"));

      assertEquals(1, registry.findRegistrationsForProcessAndState("Order", "init").size());
    } finally {
      Locale.setDefault(previous);
    }
  }

}
