package com.apqp.tools.ppap.dto;

import java.util.List;

public record PackageResult(
        Long packageId,
        String zipName,
        int fileCount,
        String pkgHash,
        List<String> files
) {
}
