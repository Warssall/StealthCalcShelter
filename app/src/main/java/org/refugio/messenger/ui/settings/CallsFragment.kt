package org.refugio.messenger.ui.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import org.refugio.messenger.R

/**
 * Llamadas: pantalla informativa con las razones técnicas por las que las
 * llamadas de voz/vídeo no están disponibles en esta versión (sin botones
 * ficticios). Ver docs/04 para el análisis completo.
 */
class CallsFragment : Fragment() {

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
                              savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.fragment_calls, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.findViewById<TextView>(R.id.calls_content).text = getString(R.string.calls_text)
    }
}
