package com.bakir.makhzan

import android.app.Application

/** يملك «محرك التطبيق» (بيانات + مزامنة + إشعارات) على مستوى العملية كي لا يتوقف بإغلاق الواجهة. */
class MakhzanApplication : Application() {
    val vm: MakhzanViewModel by lazy { MakhzanViewModel(this) }
}
