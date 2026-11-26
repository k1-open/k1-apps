package com.app.glassesApp.nav;

import java.util.ArrayList;
import java.util.List;

import utils.R1Protocol;

/**
 * 把"规划路线的折线"和"当前 GPS 点"换算成眼镜要显示的导航字段。
 * 输入坐标一律 GCJ-02。
 */
public class NavProgress {

    public static class Result {
        public long remainM;
        public int remainS;
        public int nextDistM;
        public int action = R1Protocol.NAV_STRAIGHT;
        public String road = "";
        public boolean arrived;
        public double progress; // 0..1
        public boolean located; // 是否成功把定位点贴到路线上
    }

    private static class Node {
        double lon, lat, cum;
        int step;
    }

    public static Result compute(RoutePlanApi.Plan plan, double lon, double lat) {
        Result r = new Result();
        if (plan == null || plan.steps == null || plan.steps.isEmpty()) return r;

        List<Node> nodes = new ArrayList<>();
        double cum = 0;
        for (int si = 0; si < plan.steps.size(); si++) {
            RoutePlanApi.Step s = plan.steps.get(si);
            double[][] pts = parsePoly(s.polyline);
            for (double[] pt : pts) {
                if (!nodes.isEmpty()) {
                    Node last = nodes.get(nodes.size() - 1);
                    double d = CoordUtil.distanceMeters(last.lon, last.lat, pt[0], pt[1]);
                    if (d < 1.0) continue; // 相邻路段共用点
                    cum += d;
                }
                Node n = new Node();
                n.lon = pt[0];
                n.lat = pt[1];
                n.cum = cum;
                n.step = si;
                nodes.add(n);
            }
        }

        if (nodes.size() < 2) {
            // 没有折线：只能给"距离目的地"级别的粗略信息
            r.located = false;
            r.remainM = plan.distanceM;
            r.remainS = plan.durationS;
            r.nextDistM = plan.steps.get(0).distanceM;
            r.action = plan.steps.get(0).navAction;
            r.road = plan.steps.get(0).road;
            return r;
        }

        // 找最近路段上的投影点
        double bestDist = Double.MAX_VALUE;
        double passed = 0;
        int stepIdx = 0;
        for (int i = 0; i < nodes.size() - 1; i++) {
            Node a = nodes.get(i);
            Node b = nodes.get(i + 1);
            double dx = b.lon - a.lon;
            double dy = b.lat - a.lat;
            double len2 = dx * dx + dy * dy;
            double t = 0;
            if (len2 > 1e-16) {
                t = ((lon - a.lon) * dx + (lat - a.lat) * dy) / len2;
                t = Math.max(0, Math.min(1, t));
            }
            double px = a.lon + t * dx;
            double py = a.lat + t * dy;
            double d = CoordUtil.distanceMeters(lon, lat, px, py);
            if (d < bestDist) {
                bestDist = d;
                double segLen = CoordUtil.distanceMeters(a.lon, a.lat, b.lon, b.lat);
                passed = a.cum + t * segLen;
                stepIdx = t > 0.5 ? b.step : a.step;
            }
        }

        double polyTotal = nodes.get(nodes.size() - 1).cum;
        r.located = bestDist < 80; // 离路线 80m 内才认为在路上
        r.progress = polyTotal > 0 ? Math.max(0, Math.min(1, passed / polyTotal)) : 0;

        double ratio = 1 - r.progress;
        r.remainM = plan.distanceM > 0 ? (long) (plan.distanceM * ratio)
                : (long) Math.max(0, polyTotal - passed);
        r.remainS = (int) (plan.durationS * ratio);

        // 当前路段的终点（= 下一次转弯点）
        double stepEnd = nodes.get(nodes.size() - 1).cum;
        for (Node n : nodes) {
            if (n.step == stepIdx) stepEnd = n.cum;
        }
        r.nextDistM = (int) Math.max(0, Math.min(Integer.MAX_VALUE, stepEnd - passed));

        RoutePlanApi.Step cur = plan.steps.get(Math.min(stepIdx, plan.steps.size() - 1));
        r.action = cur.navAction;
        r.road = cur.road;
        if (r.road.isEmpty() && stepIdx + 1 < plan.steps.size()) {
            r.road = plan.steps.get(stepIdx + 1).road;
        }

        if (r.remainM <= 25 || (polyTotal > 0 && passed >= polyTotal - 30)) {
            r.arrived = true;
            r.action = R1Protocol.NAV_ARRIVE;
            r.nextDistM = 0;
            r.remainM = 0;
            r.remainS = 0;
        }
        return r;
    }

    private static double[][] parsePoly(String s) {
        if (s == null || s.isEmpty()) return new double[0][];
        String[] parts = s.split(";");
        List<double[]> list = new ArrayList<>();
        for (String part : parts) {
            String[] xy = part.split(",");
            if (xy.length < 2) continue;
            try {
                list.add(new double[]{Double.parseDouble(xy[0].trim()), Double.parseDouble(xy[1].trim())});
            } catch (Exception ignore) {
            }
        }
        return list.toArray(new double[0][]);
    }
}
