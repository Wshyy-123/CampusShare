package org.campus.campussharebackend.schedule.importer.vo;

import java.util.List;

public record ImportPreviewVO(Summary summary, List<ImportItemVO> items, int replacedCount) {

    public record Summary(int total, int ready, int error, int pending) {
    }

    public static ImportPreviewVO of(List<ImportItemVO> items, int replacedCount) {
        int ready = 0, error = 0, pending = 0;
        for (ImportItemVO item : items) {
            switch (item.status()) {
                case "READY" -> ready++;
                case "ERROR" -> error++;
                default -> pending++;
            }
        }
        return new ImportPreviewVO(new Summary(items.size(), ready, error, pending), items, replacedCount);
    }
}
