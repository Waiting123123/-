package org.csu.mypetstore.controller;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
public class SiteErrorController implements ErrorController {
    // 错误分派也可能来自 POST 或拦截器。只读取容器状态码，不依赖会话或数据库。
    @RequestMapping("/error")
    public String display(HttpServletRequest request, HttpServletResponse response, Model model) {
        Object status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
        int code = status instanceof Integer value ? value : 404;
        response.setStatus(code);
        response.setHeader("Cache-Control", "no-store");
        model.addAttribute("code", code);
        model.addAttribute("heading", switch (code) {
            case 400 -> "请求参数有误";
            case 403 -> "无权操作";
            case 404 -> "页面或资源不存在";
            case 405 -> "请求方式不支持";
            default -> code >= 500 ? "服务暂时不可用" : "无法处理此请求";
        });
        model.addAttribute("hint", switch (code) {
            case 400 -> (request.getContextPath() + "/product").equals(request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI))
                    ? "商品编号须为有效正整数，请从商品列表重新选择。" : "请检查编号、页码或表单内容，修改后再试。";
            case 403 -> "请确认账号权限。若页面已过期，请重新打开页面后再操作。";
            case 404 -> "链接可能有误，或内容已移除。请从商城首页重新查找。";
            case 405 -> "请通过页面上的按钮提交操作。";
            default -> "请稍后再试。如果刚刚提交了操作，请先核对结果，避免重复提交。";
        });
        return "site-error";
    }
}
