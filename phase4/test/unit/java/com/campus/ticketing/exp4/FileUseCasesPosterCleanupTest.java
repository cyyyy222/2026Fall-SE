package com.campus.ticketing.exp4;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.campus.ticketing.common.RequestContext;
import com.campus.ticketing.dao.RecordStore;
import com.campus.ticketing.dto.queries.Queries;
import com.campus.ticketing.entity.EventEntity;
import com.campus.ticketing.entity.StoredFileEntity;
import com.campus.ticketing.enums.Role;
import com.campus.ticketing.service.core.BusinessSupport;
import com.campus.ticketing.service.core.ControlledFiles;
import com.campus.ticketing.service.core.EventUseCases;
import com.campus.ticketing.service.core.FileUseCases;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** 修复回归：删除海报后，旧文件元数据应标记删除，并在提交后清理物理文件。 */
class FileUseCasesPosterCleanupTest {
  @Test
  void removePosterMarksAndDeletesOldFileAfterCommit() {
    BusinessSupport b = mock(BusinessSupport.class);
    EventUseCases events = mock(EventUseCases.class);
    ControlledFiles files = mock(ControlledFiles.class);
    RecordStore db = mock(RecordStore.class);
    RequestContext c = new RequestContext(null, UUID.randomUUID(), "poster-cleanup-test");

    UUID eventId = UUID.randomUUID();
    UUID oldFileId = UUID.randomUUID();
    long now = 1_000L;
    EventEntity event =
        new EventEntity(
            eventId,
            UUID.randomUUID(),
            "DRAFT",
            "海报测试活动",
            null,
            "类别",
            null,
            oldFileId,
            null,
            null,
            null,
            null,
            null,
            "NOT_DUE",
            now,
            now,
            0L,
            null);
    StoredFileEntity old =
        new StoredFileEntity(
            oldFileId, UUID.randomUUID(), "POSTER", "poster/" + oldFileId,
            "image/png", 10L, "hash", now, null);

    when(b.write(any())).thenAnswer(inv -> ((Supplier<?>) inv.getArgument(0)).get());
    when(b.eventAccess(c, eventId, true, false)).thenReturn(event);
    when(b.need(EventEntity.class, eventId, true)).thenReturn(event);
    when(b.db()).thenReturn(db);
    when(b.now()).thenReturn(now);
    when(db.get(StoredFileEntity.class, oldFileId, false)).thenReturn(Optional.of(old));
    doAnswer(inv -> {
      ((Runnable) inv.getArgument(0)).run();
      return null;
    }).when(b).afterCommit(any());
    when(b.change(any(), any(), any(), any(), any(), any(), any()))
        .thenAnswer(inv -> {
          Supplier<UUID> execute = inv.getArgument(6);
          execute.get();
          return new BusinessSupport.Change<>(UUID.randomUUID(), false, null);
        });

    FileUseCases useCases = new FileUseCases(b, events, files);
    useCases.removePoster(c, eventId, new Queries.Version(0L));

    verify(db, atLeastOnce())
        .save(
            argThat(
                entity ->
                    entity instanceof StoredFileEntity f
                        && f.id().equals(oldFileId)
                        && Long.valueOf(now).equals(f.deletedAtMs())));
    verify(files).delete(old);
  }
}
