package com.sens.lush.filter;

import java.io.IOException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

/**
 * 관리 화면 (/admin/**) 공통 : 로그인 확인 + POST 위조 방지 (csrf) + 화면 캐시 · 프레임 막기.
 * servlet-context.xml 의 interceptors 에 등록 (/admin/login 은 제외).  세션 이름 posAdmin · posCsrf (사내관리시스템 로그인과 따로)
 * Spring 4.3 · 5.x 둘 다 되도록 세 메서드를 모두 둠.
 */
public class PosAdminInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws IOException {
        res.setHeader("Cache-Control", "no-store");
        res.setHeader("X-Frame-Options", "DENY");
        HttpSession ses = req.getSession(false);
        if (ses == null || ses.getAttribute("posAdmin") == null) {
            if (req.getRequestURI().endsWith(".json")) res.sendError(401);
            else res.sendRedirect(req.getContextPath() + "/admin/login");
            return false;
        }
        if ("POST".equalsIgnoreCase(req.getMethod())
                && !String.valueOf(ses.getAttribute("posCsrf")).equals(req.getParameter("csrf"))) {
            res.sendError(403, "잘못된 요청 (화면을 새로 열고 다시 하세요)");
            return false;
        }
        return true;
    }

    @Override
    public void postHandle(HttpServletRequest req, HttpServletResponse res, Object handler, ModelAndView mv) { }

    @Override
    public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) { }
}
