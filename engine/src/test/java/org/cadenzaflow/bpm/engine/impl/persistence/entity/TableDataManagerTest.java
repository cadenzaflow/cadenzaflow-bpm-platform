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
package org.cadenzaflow.bpm.engine.impl.persistence.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.util.Locale;

import org.apache.ibatis.session.SqlSession;
import org.cadenzaflow.bpm.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.cadenzaflow.bpm.engine.impl.context.Context;
import org.cadenzaflow.bpm.engine.impl.db.sql.DbSqlSession;
import org.cadenzaflow.bpm.engine.impl.db.sql.DbSqlSessionFactory;
import org.cadenzaflow.bpm.engine.impl.interceptor.CommandContext;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

public class TableDataManagerTest {

  @Test
  public void shouldReadPostgresTableMetaDataInLowerCaseIndependentOfDefaultLocale() throws Exception {
    // given
    DatabaseMetaData metaData = mock(DatabaseMetaData.class);
    when(metaData.getColumns(any(), any(), any(), any())).thenReturn(mock(ResultSet.class));
    Connection connection = mock(Connection.class);
    when(connection.getMetaData()).thenReturn(metaData);
    SqlSession sqlSession = mock(SqlSession.class);
    when(sqlSession.getConnection()).thenReturn(connection);
    DbSqlSession dbSqlSession = mock(DbSqlSession.class);
    when(dbSqlSession.getSqlSession()).thenReturn(sqlSession);
    when(dbSqlSession.getDbSqlSessionFactory()).thenReturn(mock(DbSqlSessionFactory.class));
    when(dbSqlSession.prependDatabaseTablePrefix(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
    ProcessEngineConfigurationImpl configuration = mock(ProcessEngineConfigurationImpl.class);
    when(configuration.getDatabaseType()).thenReturn(DbSqlSessionFactory.POSTGRES);
    CommandContext commandContext = mock(CommandContext.class);
    when(commandContext.getProcessEngineConfiguration()).thenReturn(configuration);
    when(commandContext.getSession(DbSqlSession.class)).thenReturn(dbSqlSession);

    // when
    Locale previous = Locale.getDefault();
    Locale.setDefault(Locale.forLanguageTag("tr-TR"));
    Context.setCommandContext(commandContext);
    try {
      new TableDataManager().getTableMetaData("ACT_RU_EXECUTION");
    } finally {
      Context.removeCommandContext();
      Locale.setDefault(previous);
    }

    // then
    ArgumentCaptor<String> tableName = ArgumentCaptor.forClass(String.class);
    verify(metaData).getColumns(any(), any(), tableName.capture(), any());
    assertThat(tableName.getValue()).isEqualTo("act_ru_execution");
  }

}
