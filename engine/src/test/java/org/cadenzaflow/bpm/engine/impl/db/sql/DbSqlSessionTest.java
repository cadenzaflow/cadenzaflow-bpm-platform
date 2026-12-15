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
package org.cadenzaflow.bpm.engine.impl.db.sql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.util.Locale;

import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.cadenzaflow.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.cadenzaflow.bpm.engine.impl.context.Context;
import org.cadenzaflow.bpm.engine.impl.interceptor.CommandContext;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

public class DbSqlSessionTest {

  @Test
  public void shouldLookUpPostgresTableInLowerCaseIndependentOfDefaultLocale() throws Exception {
    // given
    DatabaseMetaData metaData = mock(DatabaseMetaData.class);
    when(metaData.getTables(any(), any(), any(), any())).thenReturn(mock(ResultSet.class));
    Connection connection = mock(Connection.class);
    when(connection.getMetaData()).thenReturn(metaData);
    SqlSession sqlSession = mock(SqlSession.class);
    when(sqlSession.getConnection()).thenReturn(connection);
    SqlSessionFactory sqlSessionFactory = mock(SqlSessionFactory.class);
    when(sqlSessionFactory.openSession(connection)).thenReturn(sqlSession);
    DbSqlSessionFactory dbSqlSessionFactory = mock(DbSqlSessionFactory.class);
    when(dbSqlSessionFactory.getSqlSessionFactory()).thenReturn(sqlSessionFactory);
    when(dbSqlSessionFactory.getDatabaseTablePrefix()).thenReturn("");
    ProcessEngineConfigurationImpl configuration = mock(ProcessEngineConfigurationImpl.class);
    when(configuration.getDatabaseType()).thenReturn(DbSqlSessionFactory.POSTGRES);
    CommandContext commandContext = mock(CommandContext.class);
    when(commandContext.getProcessEngineConfiguration()).thenReturn(configuration);
    DbSqlSession dbSqlSession = new SimpleDbSqlSession(dbSqlSessionFactory, connection, null, null);

    // when
    Locale previous = Locale.getDefault();
    Locale.setDefault(Locale.forLanguageTag("tr-TR"));
    Context.setCommandContext(commandContext);
    try {
      dbSqlSession.isTablePresent("ACT_RU_EXECUTION");
    } finally {
      Context.removeCommandContext();
      Locale.setDefault(previous);
    }

    // then
    ArgumentCaptor<String> tableName = ArgumentCaptor.forClass(String.class);
    verify(metaData).getTables(any(), any(), tableName.capture(), any());
    assertThat(tableName.getValue()).isEqualTo("act_ru_execution");
  }

}
