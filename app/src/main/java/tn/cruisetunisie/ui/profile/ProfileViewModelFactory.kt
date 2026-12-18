package tn.cruisetunisie.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import tn.cruisetunisie.AppContainer
import tn.cruisetunisie.data.repo.FriendRepo

/**
 * Manual dependency injection for the profile screens. [otherUid] is only needed by
 * [UserProfileViewModel] (read-only profile of another member).
 */
class ProfileViewModelFactory(
    private val container: AppContainer,
    private val otherUid: String? = null,
) : ViewModelProvider.Factory {

    private val friendRepo: FriendRepo get() = container.friendRepo

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val vm: ViewModel = when {
            modelClass.isAssignableFrom(ProfileViewModel::class.java) ->
                ProfileViewModel(
                    authRepo = container.authRepo,
                    userRepo = container.userRepo,
                    friendRepo = friendRepo,
                    syncStatus = container.syncStatus,
                    online = networkAvailableFlow(container.appContext),
                )
            modelClass.isAssignableFrom(EditProfileViewModel::class.java) ->
                EditProfileViewModel(container.authRepo, container.userRepo)
            modelClass.isAssignableFrom(UserProfileViewModel::class.java) ->
                UserProfileViewModel(
                    otherUid = requireNotNull(otherUid) { "UserProfileViewModel needs a uid" },
                    authRepo = container.authRepo,
                    userRepo = container.userRepo,
                    friendRepo = friendRepo,
                )
            else -> throw IllegalArgumentException("Unknown ViewModel ${modelClass.name}")
        }
        return modelClass.cast(vm)!!
    }
}
