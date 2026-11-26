package com.app.glassesApp.nav;

import java.util.List;

/**
 * POI 搜索回调
 */
public interface OnPoiSearchListener {
    void onSuccess(List<LocationResult> results);
    void onError(String error);
}
