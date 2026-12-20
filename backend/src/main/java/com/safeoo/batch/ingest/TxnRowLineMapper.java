package com.safeoo.batch.ingest;

import org.springframework.batch.infrastructure.item.file.LineMapper;
import org.springframework.batch.infrastructure.item.file.transform.DelimitedLineTokenizer;
import org.springframework.batch.infrastructure.item.file.transform.FieldSet;
import org.springframework.batch.infrastructure.item.file.transform.IncorrectTokenCountException;

/**
 * CSV 한 줄 → {@link TxnRow}. 컬럼 수가 다른 줄도 예외로 Reader를 멈추지 않고 {@code malformed} 행으로 넘겨
 * 검증기에서 {@code INVALID_FORMAT}으로 격리한다(파일 하나의 불량 줄이 적재 전체를 멈추지 않게).
 */
public class TxnRowLineMapper implements LineMapper<TxnRow> {

    private final DelimitedLineTokenizer tokenizer = new DelimitedLineTokenizer();

    public TxnRowLineMapper() {
        tokenizer.setNames(TxnRow.HEADER.toArray(String[]::new));
        tokenizer.setStrict(true);
    }

    @Override
    public TxnRow mapLine(String line, int lineNumber) {
        FieldSet f;
        try {
            f = tokenizer.tokenize(line);
        } catch (IncorrectTokenCountException e) {
            return TxnRow.malformed(lineNumber, line);
        }
        return new TxnRow(lineNumber, line, false,
                f.readString(0), f.readString(1), f.readString(2), f.readString(3), f.readString(4),
                f.readString(5), f.readString(6), f.readString(7), f.readString(8), f.readString(9),
                f.readString(10), f.readString(11), f.readString(12), f.readString(13));
    }
}
