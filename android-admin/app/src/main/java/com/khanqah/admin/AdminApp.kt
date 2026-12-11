package com.khanqah.admin

import android.app.Application
import android.widget.Toast
import com.khanqah.admin.data.api.ApiClient
import com.khanqah.admin.data.api.TokenManager
import com.khanqah.admin.data.repository.*
import com.khanqah.admin.ui.auth.AuthViewModel
import com.khanqah.admin.ui.bugs.BugsViewModel
import com.khanqah.admin.ui.categories.CategoryViewModel
import com.khanqah.admin.ui.content.ContentViewModel
import com.khanqah.admin.ui.home.HomeViewModel
import com.khanqah.admin.ui.live.LiveViewModel
import com.khanqah.admin.ui.schedule.ScheduleViewModel
import com.khanqah.admin.ui.settings.SettingsViewModel
import com.khanqah.admin.ui.team.TeamViewModel
import com.khanqah.admin.ui.upload.UploadViewModel

class AdminApp : Application() {
    lateinit var tokenManager: TokenManager
    lateinit var authRepo: AuthRepository
    lateinit var authViewModel: AuthViewModel
    lateinit var contentViewModel: ContentViewModel
    lateinit var uploadViewModel: UploadViewModel
    lateinit var scheduleViewModel: ScheduleViewModel
    lateinit var liveViewModel: LiveViewModel
    lateinit var teamViewModel: TeamViewModel
    lateinit var bugsViewModel: BugsViewModel
    lateinit var categoryViewModel: CategoryViewModel
    lateinit var homeViewModel: HomeViewModel
    lateinit var settingsViewModel: SettingsViewModel
    lateinit var notificationsViewModel: com.khanqah.admin.ui.notifications.NotificationsViewModel

    override fun onCreate() {
        super.onCreate()
        BroadcastForegroundService.createChannel(this)
        tokenManager = TokenManager(this)
        val api = ApiClient(tokenManager).service
        val contentRepo = ContentAdminRepository(api)
        val scheduleRepo = ScheduleRepository(api)
        val bugRepo = BugRepository(api)
        val notify: (String) -> Unit = { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }

        authRepo = AuthRepository(api, tokenManager)
        authViewModel = AuthViewModel(authRepo)
        contentViewModel = ContentViewModel(contentRepo, notify)
        uploadViewModel = UploadViewModel(UploadRepository(api, this)) {
            contentViewModel.refresh()
            homeViewModel.refresh()
        }
        scheduleViewModel = ScheduleViewModel(scheduleRepo, notify)
        liveViewModel = LiveViewModel(LiveRepository(api))
        teamViewModel = TeamViewModel(TeamRepository(api), notify)
        bugsViewModel = BugsViewModel(bugRepo)
        categoryViewModel = CategoryViewModel(CategoryRepository(api), notify)
        homeViewModel = HomeViewModel(contentRepo, scheduleRepo, bugRepo)
        settingsViewModel = SettingsViewModel(SettingsRepository(api))
        notificationsViewModel = com.khanqah.admin.ui.notifications.NotificationsViewModel(
            com.khanqah.admin.data.repository.NotificationRepository(api), notify,
        )
    }
}
