CREATE TABLE IF NOT EXISTS recordatorios (
  id TEXT PRIMARY KEY, title TEXT NOT NULL, due_at INTEGER NOT NULL, notes TEXT NOT NULL DEFAULT '',
  kind TEXT NOT NULL DEFAULT 'personal',
  rule TEXT NOT NULL DEFAULT 'none',
  rev INTEGER NOT NULL CHECK(rev >= 1), updated_at INTEGER NOT NULL, deleted_at INTEGER,
  writer TEXT NOT NULL, operation_id TEXT NOT NULL, request_hash TEXT NOT NULL
) STRICT;
CREATE TABLE IF NOT EXISTS cambios (
  seq INTEGER PRIMARY KEY AUTOINCREMENT, item_id TEXT NOT NULL,
  writer TEXT NOT NULL, operation_id TEXT NOT NULL, request_hash TEXT NOT NULL,
  snapshot TEXT NOT NULL CHECK(json_valid(snapshot)), UNIQUE(writer,operation_id)
) STRICT;
-- Lo que el telefono reporta de vuelta: la ultima pasada de consulta y los avisos
-- urgentes que aplico. Es la unica forma de saber desde fuera si un aviso llego y
-- se aplico, sin mirar el telefono: una fila por id ('pasada' para las pasadas).
CREATE TABLE IF NOT EXISTS aplicados (
  id TEXT PRIMARY KEY, origen TEXT NOT NULL, seq INTEGER NOT NULL DEFAULT 0,
  due_at INTEGER NOT NULL DEFAULT 0, alarma INTEGER NOT NULL DEFAULT 0,
  cursor INTEGER NOT NULL DEFAULT 0, aplicado INTEGER NOT NULL DEFAULT 1,
  cuando INTEGER NOT NULL
) STRICT;
CREATE TRIGGER IF NOT EXISTS registrar_alta AFTER INSERT ON recordatorios BEGIN
 INSERT INTO cambios(item_id,writer,operation_id,request_hash,snapshot)
 VALUES (NEW.id,NEW.writer,NEW.operation_id,NEW.request_hash,
   json_object('id',NEW.id,'title',NEW.title,'dueAt',NEW.due_at,'notes',NEW.notes,'kind',NEW.kind,'rule',NEW.rule,'rev',NEW.rev,'updatedAt',NEW.updated_at,'deletedAt',NEW.deleted_at));
END;
CREATE TRIGGER IF NOT EXISTS registrar_cambio AFTER UPDATE ON recordatorios BEGIN
 INSERT INTO cambios(item_id,writer,operation_id,request_hash,snapshot)
 VALUES (NEW.id,NEW.writer,NEW.operation_id,NEW.request_hash,
   json_object('id',NEW.id,'title',NEW.title,'dueAt',NEW.due_at,'notes',NEW.notes,'kind',NEW.kind,'rule',NEW.rule,'rev',NEW.rev,'updatedAt',NEW.updated_at,'deletedAt',NEW.deleted_at));
END;
