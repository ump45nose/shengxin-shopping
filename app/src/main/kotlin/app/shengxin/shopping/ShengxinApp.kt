package app.shengxin.shopping

import android.app.Application
import app.shengxin.shopping.data.ShengxinDatabase
import app.shengxin.shopping.data.ShengxinRepository

class ShengxinApp : Application() {
    val database: ShengxinDatabase by lazy { ShengxinDatabase.open(this) }
    val repository: ShengxinRepository by lazy { ShengxinRepository(database) }
}
