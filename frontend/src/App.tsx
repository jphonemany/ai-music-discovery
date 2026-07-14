import { Route, Routes, Link } from "react-router-dom";
import { Dashboard } from "./pages/Dashboard";
import { Login } from "./pages/Login";
import { Library } from "./pages/Library";
import { TasteDna } from "./pages/TasteDna";
import { Recommendations } from "./pages/Recommendations";
import { GeneratePlaylist } from "./pages/GeneratePlaylist";

function App() {
  return (
    <div className="app-shell">
      <nav className="top-nav">
        <Link to="/">Dashboard</Link>
        <Link to="/library">Library</Link>
        <Link to="/taste">Taste DNA</Link>
        <Link to="/recommendations">Recommendations</Link>
        <Link to="/generate-playlist">Generate Playlist</Link>
        <Link to="/login">Login</Link>
      </nav>
      <Routes>
        <Route path="/" element={<Dashboard />} />
        <Route path="/library" element={<Library />} />
        <Route path="/taste" element={<TasteDna />} />
        <Route path="/recommendations" element={<Recommendations />} />
        <Route path="/generate-playlist" element={<GeneratePlaylist />} />
        <Route path="/login" element={<Login />} />
      </Routes>
    </div>
  );
}

export default App;
