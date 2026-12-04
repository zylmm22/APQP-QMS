package com.apqp.tools.fmea.dto;

import com.apqp.tools.fmea.entity.FmeaCharacteristic;

public record CharacteristicView(
        Long id,
        Long libraryId,
        String code,
        String description,
        String category,
        String technicalRequirement,
        String specialSymbol,
        Integer seq
) {
    public static CharacteristicView of(FmeaCharacteristic item) {
        return new CharacteristicView(item.getId(), item.getLibraryId(), item.getCode(),
                item.getDescription(), item.getCategory(), item.getTechnicalRequirement(),
                item.getSpecialSymbol(), item.getSeq());
    }
}
