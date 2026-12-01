#include <sqlite3.h>

static inline int nuvio_sqlite3_bind_text_transient(sqlite3_stmt *statement, int index, const unsigned char *text, int length) {
    return sqlite3_bind_text(statement, index, (const char *)text, length, SQLITE_TRANSIENT);
}
