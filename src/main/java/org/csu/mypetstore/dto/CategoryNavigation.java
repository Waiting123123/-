package org.csu.mypetstore.dto;

import java.util.List;

public record CategoryNavigation(
        Long id,
        String code,
        String name,
        List<CategoryNavigation> children
) {
}
