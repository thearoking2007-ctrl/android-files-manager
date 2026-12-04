package com.clean.files.ui.music

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.clean.files.R
import com.clean.files.core.player.MusicPlayerManager
import com.clean.files.data.model.FileItem
import com.clean.files.data.online.OnlineMusicPreferences
import com.clean.files.data.online.SearchHistoryManager
import com.clean.files.data.online.SearchSuggestion
import com.clean.files.data.online.echomusic.EchoLanguage
import com.clean.files.data.online.echomusic.EchoMusicRepository
import com.clean.files.data.online.echomusic.EchoSearchFilter
import com.clean.files.data.online.echomusic.EchoYouTubeClient
import com.clean.files.data.repository.FileRepository
import com.clean.files.databinding.FragmentMusicBinding
import com.clean.files.ui.MainActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Echo Music Primary Fragment.
 *
 * Implements the full YouTube Music experience matching EchoMusic (iad1tya/Echo-Music):
 * - 100% In-app unthrottled streaming (native InnerTube stream resolver)
 * - Regional language and locale switcher (Hindi, English, Punjabi, Telugu, Tamil, Bhojpuri, etc.)
 * - Rich search suggestions with direct song cards and query completions
 * - Search filters (All, Songs, Videos, Albums, Artists, Playlists)
 * - Explore, Charts, Moods & Genres, Quick Picks, and Device Library
 */
class MusicFragment : Fragment() {

    companion object {
        const val CAT_HOME = 0
        const val CAT_TRENDING = 1
        const val CAT_NEW_RELEASES = 2
        const val CAT_MOODS = 3
        const val CAT_QUICK_PICKS = 4
        const val CAT_DEVICE = 5
    }

    private var _binding: FragmentMusicBinding? = null
    private val binding get() = _binding!!

    private val echoRepo = EchoMusicRepository()
    private lateinit var fileRepository: FileRepository
    private lateinit var musicAdapter: MusicAdapter
    private lateinit var suggestionsAdapter: SearchSuggestionsAdapter

    private val musicTracks = mutableListOf<FileItem>()
    private var isCardViewMode = false

    private var activeCategory = CAT_HOME
    private var activeFilter = EchoSearchFilter.ALL
    private var activeLanguage = EchoLanguage.HINDI
    private var activeVibe = "🔥 Today's Hits"
    private var currentSearchQuery = ""
    private var continuationToken: String? = null
    private var isLoadingMore = false

    private var searchDebounceJob: Job? = null
    private var isSelectingSuggestion = false

    private val quickLanguages = listOf(
        EchoLanguage.ALL,
        EchoLanguage.HINDI,
        EchoLanguage.ENGLISH,
        EchoLanguage.PUNJABI,
        EchoLanguage.TELUGU,
        EchoLanguage.TAMIL,
        EchoLanguage.BHOJPURI,
        EchoLanguage.HARYANVI,
        EchoLanguage.BENGALI
    )

    private val vibeList = listOf(
        "🔥 Today's Hits",
        "⚡ Quick Picks",
        "🧘 Chill & Relax",
        "💪 Workout",
        "🎯 Deep Focus",
        "🎉 Party",
        "💖 Romance",
        "🌙 Sleep",
        "🎸 Rock Hits",
        "🎧 Hip Hop",
        "🌟 Pop Beats",
        "🎼 Classical",
        "💃 Dance & EDM"
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMusicBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        fileRepository = FileRepository(requireContext())
        activeLanguage = OnlineMusicPreferences.getEchoLanguage(requireContext())
        EchoYouTubeClient.activeLanguage = activeLanguage

        updateLanguageUi()
        setupRecyclerView()
        setupSuggestionsDropdown()
        setupCategoryHub()
        setupSearchFilters()
        setupLanguageChips()
        setupVibeChips()
        setupSearchBox()
        setupHeaderButtons()

        binding.swipeRefreshMusic.setColorSchemeColors(
            ContextCompat.getColor(requireContext(), R.color.liquid_cyan)
        )
        binding.swipeRefreshMusic.setOnRefreshListener {
            refreshCurrentCategory(force = true)
        }

        binding.btnRetryMusic.setOnClickListener {
            refreshCurrentCategory(force = true)
        }

        // Initial Load
        loadHomeFeed(force = false)
    }

    private fun updateLanguageUi() {
        binding.btnMusicLanguage.text = "${activeLanguage.flagEmoji} ${activeLanguage.displayName}"
    }

    private fun setupHeaderButtons() {
        binding.btnMusicLanguage.setOnClickListener {
            showLanguageSelectionDialog()
        }

        binding.btnMusicEqualizer.setOnClickListener {
            (activity as? MainActivity)?.openMusicBoosterSheet()
        }

        binding.btnMusicViewMode.setOnClickListener {
            isCardViewMode = !isCardViewMode
            val glm = GridLayoutManager(requireContext(), 2).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int {
                        return when (musicAdapter.getItemViewType(position)) {
                            MusicAdapter.VIEW_TYPE_HEADER, MusicAdapter.VIEW_TYPE_SECTION_HEADER -> 2
                            else -> 1
                        }
                    }
                }
            }
            val lm = if (isCardViewMode) glm else LinearLayoutManager(requireContext())
            binding.recyclerMusic.layoutManager = lm
            musicAdapter.isBoxView = isCardViewMode
        }
    }

    private fun showLanguageSelectionDialog() {
        val languages = EchoLanguage.values()
        val names = languages.map { "${it.flagEmoji}  ${it.displayName} (${it.nativeName})" }.toTypedArray()
        val currentIdx = languages.indexOfFirst { it == activeLanguage }.coerceAtLeast(0)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Select Music Language")
            .setSingleChoiceItems(names, currentIdx) { dialog, which ->
                val selected = languages[which]
                activeLanguage = selected
                EchoYouTubeClient.activeLanguage = selected
                OnlineMusicPreferences.setEchoLanguage(requireContext(), selected)
                updateLanguageUi()
                setupLanguageChips()
                echoRepo.clearCache()
                refreshCurrentCategory(force = true)
                dialog.dismiss()
                Toast.makeText(requireContext(), "Music language: ${selected.displayName}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun setupRecyclerView() {
        val glm = GridLayoutManager(requireContext(), 2).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int {
                    return when (musicAdapter.getItemViewType(position)) {
                        MusicAdapter.VIEW_TYPE_HEADER, MusicAdapter.VIEW_TYPE_SECTION_HEADER -> 2
                        else -> 1
                    }
                }
            }
        }
        val lm = if (isCardViewMode) glm else LinearLayoutManager(requireContext())
        binding.recyclerMusic.layoutManager = lm

        musicAdapter = MusicAdapter(
            onMusicClick = { track ->
                MusicPlayerManager.playTrackWithVibeQueue(requireContext(), track)
            },
            onMusicAction = { track, _ ->
                SongOptionsHelper.showSongOptions(requireContext(), track) {
                    MusicPlayerManager.playTrackWithVibeQueue(requireContext(), track)
                }
            },
            onPlaySection = { sectionTracks ->
                if (sectionTracks.isNotEmpty()) {
                    MusicPlayerManager.playTrack(requireContext(), sectionTracks.first(), sectionTracks)
                }
            }
        )
        musicAdapter.isBoxView = isCardViewMode
        binding.recyclerMusic.adapter = musicAdapter

        // Infinite scroll pagination for search results and charts, plus dismiss suggestions on scroll
        binding.recyclerMusic.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                super.onScrollStateChanged(recyclerView, newState)
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    if (binding.cardSearchSuggestions.visibility == View.VISIBLE) {
                        searchDebounceJob?.cancel()
                        binding.cardSearchSuggestions.visibility = View.GONE
                        binding.etMusicSearch.clearFocus()
                        hideKeyboard()
                    }
                }
            }

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                if (dy > 0 && !isLoadingMore && continuationToken != null && currentSearchQuery.isNotEmpty()) {
                    val layoutManager = recyclerView.layoutManager as? LinearLayoutManager ?: return
                    val totalItemCount = layoutManager.itemCount
                    val lastVisibleItem = layoutManager.findLastVisibleItemPosition()
                    if (totalItemCount <= (lastVisibleItem + 4)) {
                        loadMoreSearchResults()
                    }
                }
            }
        })
    }

    private fun setupSuggestionsDropdown() {
        binding.recyclerSearchSuggestions.layoutManager = LinearLayoutManager(requireContext())
        suggestionsAdapter = SearchSuggestionsAdapter(
            onSuggestionClick = { suggestion ->
                isSelectingSuggestion = true
                searchDebounceJob?.cancel()
                binding.cardSearchSuggestions.visibility = View.GONE
                hideKeyboard()
                binding.etMusicSearch.setText(suggestion.title)
                binding.etMusicSearch.setSelection(suggestion.title.length)
                binding.etMusicSearch.clearFocus()
                performSearch(suggestion.title)
                isSelectingSuggestion = false
            },
            onDeleteRecentClick = { recentItem ->
                SearchHistoryManager.removeQuery(requireContext(), recentItem.title)
                showRecentSearches()
            },
            onDirectTrackPlay = { directTrack ->
                isSelectingSuggestion = true
                searchDebounceJob?.cancel()
                binding.cardSearchSuggestions.visibility = View.GONE
                hideKeyboard()
                binding.etMusicSearch.clearFocus()
                MusicPlayerManager.playTrackWithVibeQueue(requireContext(), directTrack)
                Toast.makeText(requireContext(), "▶ Playing ${directTrack.name}", Toast.LENGTH_SHORT).show()
                isSelectingSuggestion = false
            }
        )
        binding.recyclerSearchSuggestions.adapter = suggestionsAdapter
    }

    private fun setupCategoryHub() {
        val catButtons = listOf(
            binding.btnCatHome,
            binding.btnCatTrending,
            binding.btnCatNewReleases,
            binding.btnCatMoods,
            binding.btnCatQuickPicks,
            binding.btnCatDevice
        )

        catButtons.forEachIndexed { index, button ->
            button.setOnClickListener {
                if (activeCategory == index && currentSearchQuery.isEmpty()) return@setOnClickListener
                activeCategory = index
                currentSearchQuery = ""
                binding.etMusicSearch.setText("")
                binding.btnMusicSearchClear.visibility = View.GONE
                binding.cardSearchSuggestions.visibility = View.GONE
                binding.scrollTypeFilters.visibility = View.GONE
                updateCategoryPills()
                refreshCurrentCategory(force = false)
            }
        }
    }

    private fun updateCategoryPills() {
        val catButtons = listOf(
            binding.btnCatHome,
            binding.btnCatTrending,
            binding.btnCatNewReleases,
            binding.btnCatMoods,
            binding.btnCatQuickPicks,
            binding.btnCatDevice
        )
        catButtons.forEachIndexed { index, textView ->
            if (index == activeCategory) {
                textView.setBackgroundResource(R.drawable.bg_liquid_chip_selected)
                textView.setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
            } else {
                textView.setBackgroundResource(R.drawable.bg_liquid_chip)
                textView.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_muted_light))
            }
        }
    }

    private fun setupLanguageChips() {
        binding.layoutLanguageChips.removeAllViews()
        for (lang in quickLanguages) {
            val chip = TextView(requireContext()).apply {
                val isSelected = (lang == activeLanguage) || (lang == EchoLanguage.ALL && activeLanguage == EchoLanguage.ALL)
                text = "${lang.flagEmoji} ${lang.displayName}"
                textSize = 11f
                setPadding(dpToPx(10), dpToPx(4), dpToPx(10), dpToPx(4))
                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dpToPx(6)
                }
                layoutParams = params
                gravity = Gravity.CENTER
                setBackgroundResource(if (isSelected) R.drawable.bg_liquid_chip_selected else R.drawable.bg_liquid_chip)
                setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (isSelected) R.color.white else R.color.text_muted_light
                    )
                )

                setOnClickListener {
                    if (activeLanguage == lang) return@setOnClickListener
                    activeLanguage = lang
                    EchoYouTubeClient.activeLanguage = lang
                    OnlineMusicPreferences.setEchoLanguage(requireContext(), lang)
                    updateLanguageUi()
                    setupLanguageChips()
                    echoRepo.clearCache()
                    refreshCurrentCategory(force = true)
                    Toast.makeText(requireContext(), "${lang.flagEmoji} Switched to ${lang.displayName}", Toast.LENGTH_SHORT).show()
                }
            }
            binding.layoutLanguageChips.addView(chip)
        }
    }

    private fun setupVibeChips() {
        binding.layoutVibeChips.removeAllViews()
        for (vibe in vibeList) {
            val chip = TextView(requireContext()).apply {
                text = vibe
                textSize = 11f
                setPadding(dpToPx(10), dpToPx(4), dpToPx(10), dpToPx(4))
                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dpToPx(6)
                }
                layoutParams = params
                gravity = Gravity.CENTER
                val isSelected = (vibe == activeVibe)
                setBackgroundResource(if (isSelected) R.drawable.bg_liquid_chip_selected else R.drawable.bg_liquid_chip)
                setTextColor(
                    ContextCompat.getColor(
                        requireContext(),
                        if (isSelected) R.color.white else R.color.text_muted_light
                    )
                )

                setOnClickListener {
                    activeVibe = vibe
                    setupVibeChips()
                    loadVibeFeed(vibe)
                }
            }
            binding.layoutVibeChips.addView(chip)
        }
    }

    private fun setupSearchFilters() {
        val filterButtons = listOf(
            binding.btnTypeAll to EchoSearchFilter.ALL,
            binding.btnTypeSongs to EchoSearchFilter.SONGS,
            binding.btnTypeVideos to EchoSearchFilter.VIDEOS,
            binding.btnTypeAlbums to EchoSearchFilter.ALBUMS,
            binding.btnTypeArtists to EchoSearchFilter.ARTISTS,
            binding.btnTypePlaylists to EchoSearchFilter.PLAYLISTS
        )

        filterButtons.forEach { (view, filter) ->
            view.setOnClickListener {
                if (activeFilter == filter) return@setOnClickListener
                activeFilter = filter
                updateFilterPills(filterButtons)
                if (currentSearchQuery.isNotEmpty()) {
                    performSearch(currentSearchQuery, isFilterSwitch = true)
                }
            }
        }
    }

    private fun updateFilterPills(buttons: List<Pair<TextView, EchoSearchFilter>>) {
        buttons.forEach { (view, filter) ->
            if (filter == activeFilter) {
                view.setBackgroundResource(R.drawable.bg_liquid_chip_selected)
                view.setTextColor(ContextCompat.getColor(requireContext(), R.color.white))
            } else {
                view.setBackgroundResource(R.drawable.bg_liquid_chip)
                view.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_muted_light))
            }
        }
    }

    private fun setupSearchBox() {
        binding.etMusicSearch.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && !isSelectingSuggestion) {
                if (binding.etMusicSearch.text.isEmpty()) {
                    showRecentSearches()
                } else {
                    val q = binding.etMusicSearch.text.toString().trim()
                    if (q.isNotEmpty()) {
                        fetchLiveSearchSuggestions(q)
                    }
                }
            }
        }

        binding.etMusicSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val query = s?.toString()?.trim() ?: ""
                binding.btnMusicSearchClear.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE

                if (isSelectingSuggestion) {
                    return
                }

                searchDebounceJob?.cancel()
                if (query.isEmpty()) {
                    showRecentSearches()
                } else {
                    searchDebounceJob = lifecycleScope.launch {
                        delay(250)
                        if (!isSelectingSuggestion) {
                            fetchLiveSearchSuggestions(query)
                        }
                    }
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        binding.etMusicSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                val q = binding.etMusicSearch.text.toString().trim()
                if (q.isNotEmpty()) {
                    searchDebounceJob?.cancel()
                    binding.cardSearchSuggestions.visibility = View.GONE
                    binding.etMusicSearch.clearFocus()
                    hideKeyboard()
                    performSearch(q)
                }
                true
            } else {
                false
            }
        }

        binding.btnMusicSearchGo.setOnClickListener {
            val q = binding.etMusicSearch.text.toString().trim()
            if (q.isNotEmpty()) {
                searchDebounceJob?.cancel()
                binding.cardSearchSuggestions.visibility = View.GONE
                binding.etMusicSearch.clearFocus()
                hideKeyboard()
                performSearch(q)
            }
        }

        binding.btnMusicSearchClear.setOnClickListener {
            searchDebounceJob?.cancel()
            binding.etMusicSearch.setText("")
            binding.cardSearchSuggestions.visibility = View.GONE
            binding.etMusicSearch.clearFocus()
            hideKeyboard()
            currentSearchQuery = ""
            refreshCurrentCategory(force = false)
        }
    }

    private fun showRecentSearches() {
        val recents = SearchHistoryManager.getRecentSearches(requireContext())
        if (recents.isNotEmpty()) {
            suggestionsAdapter.submitList(recents)
            binding.cardSearchSuggestions.visibility = View.VISIBLE
        } else {
            // Show top popular queries matching language
            val popHits = activeLanguage.topArtists.take(5)
            val suggestions = popHits.map { SearchSuggestion(title = it, subtitle = "Popular ${activeLanguage.displayName} Artist", type = "query") }
            suggestionsAdapter.submitList(suggestions)
            binding.cardSearchSuggestions.visibility = View.VISIBLE
        }
    }

    private fun fetchLiveSearchSuggestions(query: String) {
        if (isSelectingSuggestion) return
        lifecycleScope.launch {
            try {
                val suggestions = echoRepo.getSearchSuggestions(query)
                if (suggestions.isNotEmpty() && !isSelectingSuggestion) {
                    suggestionsAdapter.submitList(suggestions)
                    binding.cardSearchSuggestions.visibility = View.VISIBLE
                } else {
                    binding.cardSearchSuggestions.visibility = View.GONE
                }
            } catch (e: Exception) {
                binding.cardSearchSuggestions.visibility = View.GONE
            }
        }
    }

    private fun performSearch(query: String, isFilterSwitch: Boolean = false) {
        searchDebounceJob?.cancel()
        binding.cardSearchSuggestions.visibility = View.GONE
        binding.etMusicSearch.clearFocus()
        hideKeyboard()

        currentSearchQuery = query
        SearchHistoryManager.addQuery(requireContext(), query)
        binding.scrollTypeFilters.visibility = View.VISIBLE

        showLoading(true)
        hideError()

        lifecycleScope.launch {
            try {
                val result = echoRepo.search(query, activeFilter)
                musicTracks.clear()
                musicTracks.addAll(result.tracks)
                continuationToken = result.continuationToken

                musicAdapter.submitMusicList(musicTracks.toList())
                showLoading(false)

                binding.tvEmptyMusic.visibility = if (musicTracks.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                showLoading(false)
                showError("Search failed. Please check connection.")
            }
        }
    }

    private fun loadMoreSearchResults() {
        val token = continuationToken ?: return
        isLoadingMore = true

        lifecycleScope.launch {
            try {
                val result = echoRepo.search(currentSearchQuery, activeFilter, token)
                if (result.tracks.isNotEmpty()) {
                    musicTracks.addAll(result.tracks)
                    continuationToken = result.continuationToken
                    musicAdapter.submitMusicList(musicTracks.toList())
                } else {
                    continuationToken = null
                }
            } catch (e: Exception) {
                continuationToken = null
            } finally {
                isLoadingMore = false
            }
        }
    }

    private fun refreshCurrentCategory(force: Boolean) {
        if (currentSearchQuery.isNotEmpty()) {
            performSearch(currentSearchQuery)
            return
        }

        when (activeCategory) {
            CAT_HOME -> loadHomeFeed(force)
            CAT_TRENDING -> loadTrendingFeed(force)
            CAT_NEW_RELEASES -> loadNewReleasesFeed(force)
            CAT_MOODS -> loadMoodsFeed(force)
            CAT_QUICK_PICKS -> loadQuickPicksFeed(force)
            CAT_DEVICE -> loadDeviceLibrary()
        }
    }

    private fun loadHomeFeed(force: Boolean) {
        showLoading(true)
        hideError()

        lifecycleScope.launch {
            try {
                val sections = echoRepo.getHomeSections(force)
                musicTracks.clear()
                for (sec in sections) {
                    musicTracks.addAll(sec.items)
                }

                if (sections.isNotEmpty()) {
                    musicAdapter.submitHomeSections(sections)
                } else {
                    val langHits = if (activeLanguage == EchoLanguage.ALL) "Top Hits" else "${activeLanguage.displayName} Hits"
                    val fallback = echoRepo.search(langHits, EchoSearchFilter.SONGS)
                    musicTracks.addAll(fallback.tracks)
                    musicAdapter.submitMusicList(musicTracks.toList())
                }

                showLoading(false)
                binding.tvEmptyMusic.visibility = if (musicTracks.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                showLoading(false)
                showError("Could not connect to YouTube Music.")
            }
        }
    }

    private fun loadTrendingFeed(force: Boolean) {
        showLoading(true)
        hideError()

        lifecycleScope.launch {
            try {
                val trending = echoRepo.getTrendingTracks()
                musicTracks.clear()
                musicTracks.addAll(trending)
                musicAdapter.submitMusicList(musicTracks.toList())
                showLoading(false)
                binding.tvEmptyMusic.visibility = if (musicTracks.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                showLoading(false)
                showError("Could not fetch trending charts.")
            }
        }
    }

    private fun loadNewReleasesFeed(force: Boolean) {
        showLoading(true)
        hideError()

        lifecycleScope.launch {
            try {
                val explore = echoRepo.getExploreSections(force)
                val newReleaseSection = explore.find { it.title.contains("New", ignoreCase = true) || it.title.contains("Singles", ignoreCase = true) }
                val tracks = newReleaseSection?.items ?: echoRepo.search("New Releases 2026", EchoSearchFilter.SONGS).tracks

                musicTracks.clear()
                musicTracks.addAll(tracks)
                musicAdapter.submitMusicList(musicTracks.toList())
                showLoading(false)
                binding.tvEmptyMusic.visibility = if (musicTracks.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                showLoading(false)
                showError("Could not fetch new releases.")
            }
        }
    }

    private fun loadMoodsFeed(force: Boolean) {
        showLoading(true)
        hideError()

        lifecycleScope.launch {
            try {
                val tracks = echoRepo.getMoodTracks(activeVibe)
                musicTracks.clear()
                musicTracks.addAll(tracks)
                musicAdapter.submitMusicList(musicTracks.toList())
                showLoading(false)
                binding.tvEmptyMusic.visibility = if (musicTracks.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                showLoading(false)
                showError("Could not fetch moods & genres.")
            }
        }
    }

    private fun loadQuickPicksFeed(force: Boolean) {
        showLoading(true)
        hideError()

        lifecycleScope.launch {
            try {
                val home = echoRepo.getHomeSections(force)
                val quickPickSection = home.find { it.title.contains("Quick", ignoreCase = true) || it.title.contains("Listen again", ignoreCase = true) }
                val tracks = quickPickSection?.items ?: echoRepo.search("Quick Picks Music", EchoSearchFilter.SONGS).tracks

                musicTracks.clear()
                musicTracks.addAll(tracks)
                musicAdapter.submitMusicList(musicTracks.toList())
                showLoading(false)
                binding.tvEmptyMusic.visibility = if (musicTracks.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                showLoading(false)
                showError("Could not fetch quick picks.")
            }
        }
    }

    private fun loadDeviceLibrary() {
        showLoading(true)
        hideError()

        lifecycleScope.launch {
            try {
                val localSongs = fileRepository.getMusic()
                musicTracks.clear()
                musicTracks.addAll(localSongs)
                musicAdapter.submitMusicList(musicTracks.toList())
                showLoading(false)
                binding.tvEmptyMusic.text = "No songs found on device storage."
                binding.tvEmptyMusic.visibility = if (musicTracks.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                showLoading(false)
                showError("Could not read device music.")
            }
        }
    }

    private fun loadVibeFeed(vibe: String) {
        showLoading(true)
        hideError()

        lifecycleScope.launch {
            try {
                val tracks = echoRepo.getMoodTracks(vibe)
                musicTracks.clear()
                musicTracks.addAll(tracks)
                musicAdapter.submitMusicList(musicTracks.toList())
                showLoading(false)
                binding.tvEmptyMusic.visibility = if (musicTracks.isEmpty()) View.VISIBLE else View.GONE
            } catch (e: Exception) {
                showLoading(false)
                showError("Could not load vibe.")
            }
        }
    }

    private fun showLoading(show: Boolean) {
        binding.pbMusicLoading.visibility = if (show && !binding.swipeRefreshMusic.isRefreshing) View.VISIBLE else View.GONE
        if (!show) binding.swipeRefreshMusic.isRefreshing = false
    }

    private fun showError(msg: String) {
        binding.layoutMusicError.visibility = View.VISIBLE
        binding.tvErrorMessage.text = msg
    }

    private fun hideError() {
        binding.layoutMusicError.visibility = View.GONE
    }

    private fun hideKeyboard() {
        val imm = ContextCompat.getSystemService(requireContext(), InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(binding.etMusicSearch.windowToken, 0)
    }

    private fun dpToPx(dp: Int): Int {
        return (dp * resources.displayMetrics.density).toInt()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        searchDebounceJob?.cancel()
        _binding = null
    }
}
