package org.csu.mypetstore.controller;

import org.springframework.core.io.ResourceLoader;

final class ProductImages {
    private ProductImages() {}

    static String imagePath(ResourceLoader resources, String path) {
        if (path != null && path.startsWith("images/") && !path.contains("..")
                && resources.getResource("classpath:/static/" + path).isReadable()) {
            return "/" + path;
        }
        return "/images/logo.png";
    }
}
