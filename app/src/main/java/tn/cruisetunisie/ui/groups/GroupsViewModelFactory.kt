package tn.cruisetunisie.ui.groups

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import tn.cruisetunisie.AppContainer

/**
 * Manual dependency injection for the groups screens. [groupId] is only needed by
 * [GroupDetailViewModel] (shared by the detail screen and its Members/Events tabs).
 */
class GroupsViewModelFactory(
    private val container: AppContainer,
    private val groupId: String? = null,
) : ViewModelProvider.Factory {

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val vm: ViewModel = when {
            modelClass.isAssignableFrom(GroupsViewModel::class.java) ->
                GroupsViewModel(container.groupRepo, container.authRepo)
            modelClass.isAssignableFrom(CreateGroupViewModel::class.java) ->
                CreateGroupViewModel(container.groupRepo, container.authRepo)
            modelClass.isAssignableFrom(GroupDetailViewModel::class.java) ->
                GroupDetailViewModel(
                    groupId = requireNotNull(groupId) { "GroupDetailViewModel needs a groupId" },
                    groupRepo = container.groupRepo,
                    authRepo = container.authRepo,
                    eventDao = container.db.eventDao(),
                )
            else -> throw IllegalArgumentException("Unknown ViewModel ${modelClass.name}")
        }
        return modelClass.cast(vm)!!
    }
}
